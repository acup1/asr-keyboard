#!/usr/bin/env bash
set -euo pipefail

ndk=$1
api=$2
output=$3
export CARGO_TARGET_DIR=$4

case "$(uname -s)" in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) echo "Use a macOS or Linux Android NDK." >&2; exit 1 ;;
esac
toolchain="$ndk/toolchains/llvm/prebuilt/$host/bin"

build() {
    local abi=$1
    local target=$2
    cargo build --manifest-path native/tinyasr/Cargo.toml --release --features c-api \
        --locked --offline --target "$target"
    mkdir -p "$output/$abi"
    "$toolchain/$target$api-clang" -shared -O2 -Wall -Wextra -Werror \
        -fvisibility=hidden -Wl,--exclude-libs,ALL -Wl,--no-undefined \
        -Wl,-z,max-page-size=16384 -Wl,-soname,libtinyasr_jni.so \
        -I native/tinyasr/include native/recognizer.c \
        "$CARGO_TARGET_DIR/$target/release/libtinyasr.a" \
        -ldl -llog -lm -o "$output/$abi/libtinyasr_jni.so"
}

build arm64-v8a aarch64-linux-android
build x86_64 x86_64-linux-android
