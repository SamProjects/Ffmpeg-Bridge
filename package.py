import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

work = Path(sys.argv[1])
abis = sys.argv[2:]
version = dict(line.split("=", 1) for line in Path("ffmpeg-source.conf").read_text().splitlines())["FFMPEG_VERSION"]
dist = work / "dist"
dist.mkdir(exist_ok=True)
libraries = ("avutil", "swresample", "swscale", "avcodec", "avformat",
             "avfilter", "avdevice", "avbridge")
machines = {"arm64-v8a": 183, "armeabi-v7a": 40, "x86": 3, "x86_64": 62}


def check_android_binary(path, abi, executable):
    with path.open("rb") as binary:
        header = binary.read(20)
    if header[:4] != b"\x7fELF" or int.from_bytes(header[18:20], "little") != machines[abi]:
        raise ValueError(f"Unexpected ELF architecture in {path}")
    info = subprocess.check_output(["readelf", "-W", "-S", "-n", "-d", "-l", path], text=True)
    marker = "INTERP" if executable else f"Library soname: [{path.name}]"
    for field in (".debug_info", ".debug_line", ".symtab", "Build ID:", marker):
        if field not in info:
            raise ValueError(f"{path} lacks {field}")
    segments = [line for line in info.splitlines() if line.strip().startswith("LOAD ")]
    if not segments or any(int(line.split()[-1], 16) < 16384 for line in segments):
        raise ValueError(f"Insufficient alignment in {path}")


manifest = """<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.haiwaidao.ffmpegbridge">
    <uses-sdk android:minSdkVersion="24" />
</manifest>
"""
aar = dist / f"ffmpeg-bridge-{version}.aar"
symbols = dist / "native-debug-symbols.zip"
with tempfile.TemporaryDirectory() as directory:
    classes = Path(directory) / "classes"
    classes.mkdir()
    jar = Path(directory) / "classes.jar"
    subprocess.run(["javac", "--release", "8", "-d", classes, "AvBridge.java", "MediaTools.java", "CommandQueue.java"], check=True)
    kotlin = Path(directory) / "kotlin"
    dependencies = os.pathsep.join([str(classes), os.environ["ANDROID_JAR"], os.environ["COROUTINES_JAR"]])
    subprocess.run(["kotlinc", "AndroidMedia.kt", "Compatibility.kt", "StreamRoutes.kt", "-cp", dependencies,
                    "-jvm-target", "1.8", "-d", kotlin], check=True)
    subprocess.run(["jar", "cf", jar, "-C", classes, ".", "-C", kotlin, "."], check=True)
    with zipfile.ZipFile(aar, "w", zipfile.ZIP_DEFLATED) as archive, \
            zipfile.ZipFile(symbols, "w", zipfile.ZIP_DEFLATED) as debug:
        archive.writestr("AndroidManifest.xml", manifest)
        archive.writestr("R.txt", "")
        archive.writestr("proguard.txt", "-keep class com.haiwaidao.ffmpegbridge.AvBridge { *; }\n")
        archive.write(jar, "classes.jar")
        archive.write("LICENSE", "META-INF/avbridge/COPYING.MITNC")
        archive.write("LICENSE-SCOPE.md", "META-INF/avbridge/LICENSE-SCOPE.md")
        for name in ("COPYING.GPLv3", "COPYING.LGPLv3", "LICENSE.md"):
            archive.write(work / "ffmpeg" / name, f"META-INF/avbridge/{name}")
        if not os.environ.get("CODEC_ROOT") or Path(os.environ["CODEC_ROOT"]) == work / "codecs":
            archive.write(work / "opus" / "COPYING", "META-INF/avbridge/COPYING.Opus")
        for abi in abis:
            for tool, name in (("ffmpeg", "libavcommand.so"), ("ffprobe", "libavprobe.so")):
                binary = work / "install" / abi / "bin" / tool
                check_android_binary(binary, abi, True)
                archive.write(binary, f"jni/{abi}/{name}")
                debug.write(binary, f"{abi}/{name}")
            for library in libraries:
                path = work / "install" / abi / "lib" / f"lib{library}.so"
                check_android_binary(path, abi, False)
                archive.write(path, f"jni/{abi}/{path.name}")
                debug.write(path, f"{abi}/{path.name}")

with zipfile.ZipFile(aar) as archive, zipfile.ZipFile(symbols) as debug:
    for name in debug.namelist():
        if debug.read(name) != archive.read("jni/" + name):
            raise ValueError(name)
print(aar)
