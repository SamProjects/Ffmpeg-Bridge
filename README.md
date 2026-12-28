# AvBridge Android

A Java and JNI library for local media files, built directly against
[FFmpeg 9.0.2](https://github.com/FFmpeg/FFmpeg/commit/946fcce07b6dcd0331c8cc609192aeff5e1924f8).
Android API 24 or later. Use a worker thread for blocking I/O.

Copy the AAR to the app's libs directory. In the app's build.gradle.kts use
`implementation(files("libs/avbridge-9.0.2.aar"))` inside dependencies.
Use Android Gradle Plugin 8.5.1 or newer for 16 KB page alignment.

```java
import dev.samprojects.avbridge.AvBridge;
import java.io.File;

// Inside a method that handles IOException
String version = AvBridge.version();
long duration = AvBridge.durationUs(new File(directory, "input.mp4"));
AvBridge.remux(new File(directory, "input.mp4"), new File(directory, "output.mkv"));
```

Duration is in microseconds, with -1 for unknown. Remux copies encoded streams
without re-encoding. Use a new output path in a writable directory and a
single-file container compatible with every input stream. The Java API does
not expose CLI commands, transcoding, FFprobe JSON or asynchronous sessions.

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
Manual GitHub Actions runs produce a download. Pushing a v-prefixed tag
publishes a GitHub Release with the corresponding sources and checksums.

To rebuild from release assets, run `sha256sum -c SHA256SUMS` in the directory
containing all assets. Extract avbridge-source.tar.gz, change into
avbridge-android, create out, extract ffmpeg-9.0.2-source.tar.gz into out,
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

Only the independent smoke check [tests/Smoke.java](tests/Smoke.java) uses
the custom restrictive source-available [MIT-No-Claude 2.0](tests/LICENSE)
license. It is optional and excluded from the AAR. Prior grants remain effective.
