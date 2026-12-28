# FFmpeg-Bridge

A Java and JNI library for local media files, built directly against
[FFmpeg 9.0.2](https://github.com/FFmpeg/FFmpeg/commit/946fcce07b6dcd0331c8cc609192aeff5e1924f8).
Android API 24 or later. Use a worker thread for blocking I/O.

Copy the AAR to the app's libs directory. In the app's build.gradle.kts use
`implementation(files("libs/ffmpeg-bridge-9.0.2.aar"))` inside dependencies.
Use Android Gradle Plugin 8.5.1 or newer for 16 KB page alignment.

```java
import com.haiwaidao.ffmpegbridge.AvBridge;
import java.io.File;

// Inside a method that handles IOException
String version = AvBridge.version();
long duration = AvBridge.durationUs(new File(directory, "input.mp4"));
AvBridge.remux(new File(directory, "input.mp4"), new File(directory, "output.mkv"));
```

Duration is in microseconds, with -1 for unknown. Remux copies encoded streams
without re-encoding. Use a new output path in a writable directory and a
single-file container compatible with every input stream. Use MediaTools for command execution and transcoding.

## Build and release

On Linux x86-64 install Git, Bash, Python 3, GNU Make, GCC, binutils, JDK 21
and Android NDK r27d. Export ANDROID_NDK_HOME pointing to the NDK directory.
Run from a clean checkout with a fresh out directory.

```sh
bash build.sh arm64-v8a
# For a complete release, build all ABIs instead
bash build.sh
bash release.sh
```

The default build targets arm64-v8a, armeabi-v7a, x86 and x86_64. It enables
MediaCodec and zlib with shared libraries, without optional GPL or nonfree
components. The AAR and debug ZIP contain identical unstripped libraries.
Use the ZIP only with a matching build. Release assets are in out/dist.
Push to main or run Android AAR manually on main to build, test and publish.
The first release for each FFmpeg version uses its exact number. Later commits
receive numeric suffixes such as 9.0.2-1 and 9.0.2-2. Retrying a tagged commit
reuses its version. The Git tag, Release title, AAR and Maven version agree.

To rebuild from release assets, run `sha256sum -c SHA256SUMS` in the directory
containing all assets. Extract ffmpeg-bridge-source.tar.gz, change into
ffmpeg-bridge, create out, extract ffmpeg-9.0.2-source.tar.gz and opus-1.5.2-source.tar.gz into out,
then run `USE_LOCAL_SOURCE=1 bash build.sh` with the desired ABI arguments.
The same option allows rebuilding with a modified FFmpeg source tree.
Replace the AAR and rebuild the consuming application to relink.

## Licensing

FFmpeg is copyright its contributors. This build uses the GNU Lesser General
Public License version 3 or later. See [LICENSE](LICENSE), [COPYING.GPLv3](COPYING.GPLv3)
and FFmpeg's LICENSE.md in its source archive. The Java and JNI bridge,
build scripts and release workflow are provided under LGPL-3.0-or-later.
Preserve notices, supply corresponding source and allow library replacement
and debugging of modifications when distributing the combined application.

The independent checks [Smoke](tests/Smoke.java), [Commands](tests/Commands.java) [Kotlin checks](tests/AndroidHost.kt), [Kotlin runner](tests/kotlin.sh), [device checks](tests/device.sh) and [host runner](tests/commands.sh) use
the custom restrictive source-available [MIT-No-Claude 2.0](tests/LICENSE)
license. They are optional and excluded from the AAR. Prior grants remain effective.

## Isolated FFmpeg and FFprobe commands

The AAR includes two Android PIE executables packaged as native files.
Set `android { packaging { jniLibs { useLegacyPackaging = true } } }` in
the app's Gradle Kotlin DSL and verify that the installed native library
directory contains executable libavcommand.so and libavprobe.so files.
Keep these files in the package manager's installation directory. Test
device execution before deploying. CLI processes have no app Java VM,
so hardware codecs requiring JNI need separate device validation.

```java
MediaTools tools = new MediaTools(new File(context.getApplicationInfo().nativeLibraryDir));
MediaTools.Session job = tools.start(false, line -> Log.d("encode", line),
        "-y", "-i", source, "-c:v", "mpeg4", "-c:a", "aac", destination);
job.completion().whenComplete((code, error) -> {
    // Handle exit or failure, posting UI work to the main thread.
});
```

Pass individual arguments without shell quoting. Use tools.mediaInfo(path)
on a worker thread to obtain FFprobe JSON. Session.positionUs() tracks the
last reported timestamp. Session.log() retains up to 65,536 characters.
The line listener receives progress and diagnostic messages on a monitoring
thread. Keep it nonblocking. Use job.cancel() to stop a process and
tools.sessions() to list active jobs on that instance.

For pipe:0 write to job.input() and close it at EOF. For pipe:1 and raw
FFprobe commands drain job.output() concurrently before awaiting completion.
Use separate threads for large simultaneous reads and writes to prevent pipe
backpressure. Supply trusted arguments only. Android content URIs need
app-managed streams or local files.

For simultaneous input and output, tools.transfer(input, output, args...)
pumps both pipes concurrently. Include -i pipe:0 and an explicit format
for pipe:1. The caller closes its streams and must unblock any stalled input
provider on cancellation. Session.awaitOrCancel(timeout, unit) requests
termination when the deadline expires and throws TimeoutException.

The host command tests require JDK 21 and installed ffmpeg and ffprobe.
Run `bash tests/commands.sh` from the repository root.

## Task queue and updates

CommandQueue accepts file-output FFmpeg jobs with a priority, maximum number
of concurrent processes and a pending-job limit. Higher priorities run first
among waiting jobs. Equal priorities run in submission order. Closing the
queue cancels pending jobs. Running jobs finish unless explicitly cancelled.

The weekly GitHub Actions release check and `bash check-ffmpeg.sh` report the
latest stable tag from the official FFmpeg repository. To upgrade, pin the
version and its peeled commit in ffmpeg-source.conf, then build in a fresh
absolute WORK directory. Run the host tests and Android device tests before
merging into main. GitHub Packages publishes the SDK under
`com.haiwaidao:ffmpeg-bridge` with the same version as GitHub Releases.

## Android and Kotlin integration

Use Kotlin 2.1.21, JDK 21, and the Android 35 platform. Before building, put
kotlinc on PATH and set ANDROID_JAR to the platform android.jar and
COROUTINES_JAR to kotlinx-coroutines-core-jvm.jar. The workflow installs
these tools. Local AAR consumers should add Kotlin stdlib 2.1.21 and
org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2. Maven consumers get
the dependencies through the published POM.

Initialize the command facade with FFmpegKitConfig.initialize(applicationContext).
The com.arthenica.ffmpegkit namespace provides common command calls,
argument arrays, completion callbacks, cancellation and recent session lookup.
The facade retains ten completed sessions. Prefer MediaTools for incremental
output, because facade output is collected as text.

```kotlin
val tools = context.mediaTools()
val job = tools.ffmpeg("-i", source, "-c:a", "aac", destination)
val observer = launch { job.progress().collect { microseconds -> updateUi(microseconds) } }
val code = job.awaitExit()
observer.join()
```

Cancelling the coroutine awaiting exit cancels the process. For SAF, pass
distinct granted content URIs to context.transcode(input, output, Preset.VIDEO).
This copies the input and stages the result in app cache. A hardware AVC
attempt can fall back to MPEG-4 Part 2 in MP4. Use Preset.AUDIO for AAC or
Preset.COPY for a Matroska remux. A failed final provider write may leave
partial output. Hardware support depends on the installed device and CLI.

StreamRoutes maps single-use ffkitmem and ffkitstream addresses to a single
input/output pipe pair. Register inputs with memory(bytes) or input(stream),
and sinks with output(stream). Pass the resulting URLs as individual arguments
to execute. Use streamable formats with explicit output format. The caller
owns the streams. For finite input, executeSeekable(cacheDir, *args) stages registered routes
in a private directory. This supports repeated inputs, seeking and multiple
independent outputs. Specify the muxer with -f for each output. Files are
copied to the caller's streams after successful encoding and deleted on exit.

The standard build uses CMake 3.31 and Ninja to build Xiph Opus 1.5.2.
The release includes the Opus license and sources. For custom external encoders set CODEC_ROOT to a directory containing an
include directory and lib directory under each ABI name. Supported static
PIC archives are libvpx.a, libmp3lame.a and libopus.a. Supply matching
pkg-config files under lib/pkgconfig. Include the relevant external sources,
build instructions and notices when distributing such custom builds.
