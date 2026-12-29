# FFmpeg-Bridge license scope

The custom restrictive, source-available MIT-No-Claude 2.0 license (not OSI
open source) in the repository LICENSE applies to the following original
files and their compiled forms, including the SDK classes in classes.jar.
In release assets and META-INF/avbridge the same text is named COPYING.MITNC.

- `AndroidMedia.kt`
- `AvBridge.java`
- `CommandQueue.java`
- `Compatibility.kt`
- `MediaTools.java`
- `StreamRoutes.kt`
- `check-ffmpeg.sh`
- `release_version.py`
- `release.sh`
- `.github/workflows/android.yml`
- `.github/workflows/ffmpeg-update.yml`
- `.github/workflows/maven.yml`
- `README.md`
- `tests/AndroidHost.kt`
- `tests/Commands.java`
- `tests/Smoke.java`
- `tests/commands.sh`
- `tests/device.sh`
- `tests/kotlin.sh`

Section 2 prohibits Anthropic access and use, including use by others through
Claude APIs, agents and third-party integrations to read or process covered
material. See LICENSE for the full terms. Earlier grants remain effective.

## Separate components

- `bridge.c`, `build.sh`, `opus.sh`, `package.py`, `ffmpeg-source.conf` and
  `pom.xml` remain LGPL-3.0-or-later. See COPYING.LGPLv3 and COPYING.GPLv3.
- FFmpeg libraries and tools in the standard build remain LGPL-3.0-or-later.
  See FFmpeg's LICENSE.md. Opus retains its own terms in COPYING.Opus.
  Third-party code and license texts retain their respective terms.

The AAR is a mixed distribution. No MIT-No-Claude restrictions apply to
the separate components above. Recipients may replace and relink the LGPL
libraries with compatible modified versions and reverse engineer the combined
work for debugging those modifications as required by LGPLv3 section 4.
Preserve all applicable notices and provide corresponding sources when
redistributing. Include COPYING.MITNC and this scope with SDK copies.
