#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
root=$PWD
source "$root/ffmpeg-source.conf"
work=${WORK:-$root/out}
src=$work/ffmpeg
tools=${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/bin
export PATH="$tools:$PATH"
mkdir -p "$work"
if [[ ! -d "$src" ]]; then
    git clone --depth 1 --branch "n$FFMPEG_VERSION" https://github.com/FFmpeg/FFmpeg.git "$src"
fi
if [[ -d "$src/.git" ]]; then
    [[ $(git -C "$src" rev-parse HEAD) == "$FFMPEG_COMMIT" ]]
    git -C "$src" diff --quiet HEAD
elif [[ ${USE_LOCAL_SOURCE:-0} != 1 ]]; then
    echo "For a verified source archive, set USE_LOCAL_SOURCE=1" >&2
    exit 1
fi
if (( $# == 0 )); then
    set -- arm64-v8a armeabi-v7a x86 x86_64
fi
if [[ -z ${CODEC_ROOT:-} ]]; then
    bash opus.sh "$@"
    export CODEC_ROOT="$work/codecs"
fi
for abi in "$@"; do
    flags=()
    case "$abi" in
        arm64-v8a) arch=aarch64; target=aarch64-linux-android ;;
        armeabi-v7a) arch=arm; target=armv7a-linux-androideabi; flags=(--cpu=armv7-a) ;;
        x86) arch=x86; target=i686-linux-android; flags=(--disable-asm --enable-pic) ;;
        x86_64) arch=x86_64; target=x86_64-linux-android; flags=(--disable-asm --enable-pic) ;;
        *) exit 2 ;;
    esac
    cc="$tools/${target}24-clang"
    prefix="$work/install/$abi"
    if [[ -n ${CODEC_ROOT:-} ]]; then
        codecs="$CODEC_ROOT/$abi"
        export PKG_CONFIG_LIBDIR="$codecs/lib/pkgconfig"
        flags+=("--pkg-config-flags=--static" "--extra-libs=-lm")
        flags+=("--extra-cflags=-I$codecs/include" "--extra-ldflags=-L$codecs/lib -Wl,-z,max-page-size=16384 -Wl,--build-id=sha1")
        for codec in libvpx libmp3lame libopus; do
            case "$codec" in
                libvpx) archive=libvpx.a ;;
                libmp3lame) archive=libmp3lame.a ;;
                libopus) archive=libopus.a ;;
            esac
            if [[ -f "$codecs/lib/$archive" ]]; then
                flags+=("--enable-$codec")
            fi
        done
    fi
    mkdir -p "$work/build/$abi"
    (
        cd "$work/build/$abi"
        "$src/configure" --prefix="$prefix" --target-os=android --arch="$arch" \
            --enable-cross-compile --cc="$cc" --cxx="$cc++" --ar=llvm-ar \
            --ranlib=llvm-ranlib --nm=llvm-nm --strip=llvm-strip \
            --enable-shared --disable-static --disable-ffplay --enable-ffmpeg --enable-ffprobe --disable-doc \
            --disable-autodetect --enable-zlib --enable-jni --enable-mediacodec \
            --disable-gpl --disable-nonfree --enable-version3 --disable-stripping \
            --enable-debug=2 --extra-ldflags="-Wl,-z,max-page-size=16384 -Wl,--build-id=sha1" \
            "${flags[@]}"
        make -j"${JOBS:-4}" install
    )
    "$cc" -shared -Wl,-soname,libavbridge.so -Wl,--no-undefined -fPIC -g -O2 -Wl,-z,max-page-size=16384 -Wl,--build-id=sha1 \
        -I"$prefix/include" bridge.c -L"$prefix/lib" -lavformat -lavcodec -lavutil \
        -o "$prefix/lib/libavbridge.so"
done
python3 package.py "$work" "$@"
