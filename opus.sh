#!/usr/bin/env bash
set -euo pipefail
work=${WORK:-$PWD/out}
if [[ ! -d $work/opus ]]; then
    git clone --depth 1 --branch v1.5.2 https://github.com/xiph/opus.git "$work/opus"
fi
if [[ -d $work/opus/.git ]]; then
    [[ $(git -C "$work/opus" rev-parse HEAD) == ddbe48383984d56acd9e1ab6a090c54ca6b735a6 ]]
    git -C "$work/opus" diff --quiet HEAD
else
    [[ ${USE_LOCAL_SOURCE:-0} == 1 ]]
fi
for abi in "$@"; do
    cmake -S "$work/opus" -B "$work/opus-build/$abi" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-24 \
        -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
        -DOPUS_INSTALL_PKG_CONFIG_MODULE=ON -DOPUS_BUILD_TESTING=OFF \
        -DCMAKE_INSTALL_PREFIX="$work/codecs/$abi"
    cmake --build "$work/opus-build/$abi" --parallel "${JOBS:-4}" --target install
done
