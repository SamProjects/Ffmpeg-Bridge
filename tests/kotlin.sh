#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
set -euo pipefail
directory=$(mktemp -d)
trap 'rm -rf "$directory"' EXIT
ln -s "$(command -v ffmpeg)" "$directory/libavcommand.so"
ln -s "$(command -v ffprobe)" "$directory/libavprobe.so"
unzip -p "$1" classes.jar > "$directory/classes.jar"
classpath="$directory/classes.jar:$COROUTINES_JAR:$ANDROID_JAR"
kotlinc tests/AndroidHost.kt -cp "$classpath" -d "$directory/check.jar"
timeout 30 kotlin -cp "$directory/check.jar:$classpath" com.haiwaidao.ffmpegbridge.AndroidHostKt "$directory"
