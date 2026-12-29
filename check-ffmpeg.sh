#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
set -euo pipefail
cd "$(dirname "$0")"
source ffmpeg-source.conf
refs=$(git ls-remote --tags --refs https://github.com/FFmpeg/FFmpeg.git 'refs/tags/n*')
latest=$(printf '%s\n' "$refs" | awk '$2 ~ /^refs\/tags\/n[0-9]+\.[0-9]+(\.[0-9]+)?$/ {sub(/^refs\/tags\/n/, "", $2); print $2}' | sort -V | tail -1)
[[ -n "$latest" ]]
printf 'Pinned FFmpeg %s. Latest official stable tag %s.\n' "$FFMPEG_VERSION" "$latest"
if [[ -n ${GITHUB_STEP_SUMMARY:-} ]]; then
    printf 'Pinned FFmpeg **%s**. Latest official stable tag **%s**.\n' "$FFMPEG_VERSION" "$latest" >> "$GITHUB_STEP_SUMMARY"
fi
