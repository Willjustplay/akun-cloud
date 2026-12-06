#!/usr/bin/env bash
set -euo pipefail

# Builds native Rust `libobsidian_uniffi.so` for Android ABIs (arm64-v8a, armeabi-v7a, x86_64)
# with 16 KB ELF page alignment (Android 15/16 compatible) and copies them into app/src/main/jniLibs/.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUST_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$RUST_DIR/.." && pwd)"
JNI_LIBS_DIR="$REPO_ROOT/app/src/main/jniLibs"

# Locate Android NDK automatically
NDK_DIR="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
if [ -z "$NDK_DIR" ] && [ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME/ndk" ]; then
  NDK_DIR="$(ls -1d "$ANDROID_HOME/ndk"/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [ -z "$NDK_DIR" ] || [ ! -d "$NDK_DIR" ]; then
  echo "ERROR: Android NDK not found. Set ANDROID_NDK_HOME or install NDK via sdkmanager." >&2
  exit 1
fi

HOST_TAG="linux-x86_64"
case "$(uname -s)" in
  Darwin) HOST_TAG="darwin-x86_64" ;;
  MINGW*|MSYS*|CYGWIN*) HOST_TAG="windows-x86_64" ;;
esac

TOOLCHAIN_BIN="$NDK_DIR/toolchains/llvm/prebuilt/$HOST_TAG/bin"
if [ ! -d "$TOOLCHAIN_BIN" ]; then
  echo "ERROR: NDK LLVM toolchain bin directory not found at $TOOLCHAIN_BIN" >&2
  exit 1
fi

API_LEVEL=24
echo "Using Android NDK: $NDK_DIR (minSdk API $API_LEVEL)"

rustup target add \
  aarch64-linux-android \
  armv7-linux-androideabi \
  x86_64-linux-android

export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN_BIN/aarch64-linux-android${API_LEVEL}-clang"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="$TOOLCHAIN_BIN/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"

export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$TOOLCHAIN_BIN/armv7a-linux-androideabi${API_LEVEL}-clang"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_AR="$TOOLCHAIN_BIN/llvm-ar"

export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$TOOLCHAIN_BIN/x86_64-linux-android${API_LEVEL}-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_AR="$TOOLCHAIN_BIN/llvm-ar"
export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"

cd "$RUST_DIR"

build_abi() {
  local target="$1"
  local abi="$2"
  echo "=== Building obsidian-uniffi ($target -> $abi) ==="
  cargo build -p obsidian-uniffi --release --lib --target "$target"
  mkdir -p "$JNI_LIBS_DIR/$abi"
  cp "target/$target/release/libobsidian_uniffi.so" "$JNI_LIBS_DIR/$abi/libobsidian_uniffi.so"
  ls -lh "$JNI_LIBS_DIR/$abi/libobsidian_uniffi.so"
}

build_abi "aarch64-linux-android" "arm64-v8a"
build_abi "armv7-linux-androideabi" "armeabi-v7a"
build_abi "x86_64-linux-android" "x86_64"

echo "All Android Rust UniFFI native libraries built successfully into $JNI_LIBS_DIR"
