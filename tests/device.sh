#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-MIT-No-Claude-2.0
set -euo pipefail
abi=$(adb shell getprop ro.product.cpu.abi | tr -d '\r')
folder=$(mktemp -d)
remote=/data/local/tmp/avbridge-$$
trap 'rm -rf "$folder"; adb shell rm -rf "$remote"' EXIT
unzip -q "$1" "jni/$abi/*" -d "$folder"
adb shell mkdir "$remote"
adb push "$folder/jni/$abi/." "$remote/"
adb shell "cd $remote && chmod 755 libavcommand.so libavprobe.so && export LD_LIBRARY_PATH=$remote && ./libavcommand.so -v error -f lavfi -i testsrc2=size=64x64:duration=1 -f lavfi -i sine=d=1 -c:v mpeg4 -c:a libopus clip.mkv && ./libavprobe.so -v error -show_streams -of json clip.mkv" > "$folder/result.json"
python3 - "$folder/result.json" <<'PY'
import json
import sys
with open(sys.argv[1]) as source:
    streams = json.load(source)["streams"]
assert any(s["codec_name"] == "opus" for s in streams)
stream = streams[0]
assert stream["codec_name"] == "mpeg4" and stream["width"] == 64
PY
