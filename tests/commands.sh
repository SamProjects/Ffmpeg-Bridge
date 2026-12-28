#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
set -euo pipefail
directory=$(mktemp -d)
trap 'rm -rf "$directory"' EXIT
ln -s "$(command -v ffmpeg)" "$directory/libavcommand.so"
ln -s "$(command -v ffprobe)" "$directory/libavprobe.so"
javac --release 8 -d "$directory" MediaTools.java tests/Commands.java
timeout 30 java -cp "$directory" Commands "$directory" "$directory/test video.mp4"
