#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
set -euo pipefail
cd "$(dirname "$0")"
source ffmpeg-source.conf
work=${WORK:-$PWD/out}
dist=$work/dist
git -C "$work/ffmpeg" archive --prefix=ffmpeg/ --format=tar.gz HEAD > "$dist/ffmpeg-$FFMPEG_VERSION-source.tar.gz"
if [[ -z ${CODEC_ROOT:-} ]]; then
    git -C "$work/opus" archive --prefix=opus/ --format=tar.gz HEAD > "$dist/opus-1.5.2-source.tar.gz"
    cp "$work/opus/COPYING" "$dist/COPYING.Opus"
fi
git archive --prefix=ffmpeg-bridge/ --format=tar.gz HEAD > "$dist/ffmpeg-bridge-source.tar.gz"
cp LICENSE "$dist/COPYING.MITNC"
cp COPYING.LGPLv3 COPYING.GPLv3 LICENSE-SCOPE.md README.md "$dist/"
cd "$dist"
sha256sum *.aar *.zip *.tar.gz COPYING.* LICENSE-SCOPE.md README.md > SHA256SUMS
sha256sum -c SHA256SUMS
