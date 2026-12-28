#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source ffmpeg-source.conf
work=${WORK:-$PWD/out}
dist=$work/dist
git -C "$work/ffmpeg" archive --prefix=ffmpeg/ --format=tar.gz HEAD > "$dist/ffmpeg-$FFMPEG_VERSION-source.tar.gz"
git archive --prefix=avbridge-android/ --format=tar.gz HEAD > "$dist/avbridge-source.tar.gz"
cp LICENSE "$dist/COPYING.LGPLv3"
cp COPYING.GPLv3 README.md "$dist/"
cd "$dist"
sha256sum *.aar *.zip *.tar.gz COPYING.* README.md > SHA256SUMS
sha256sum -c SHA256SUMS
