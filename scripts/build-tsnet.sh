#!/bin/sh
# SPDX-FileCopyrightText: 2026 ybblab
# SPDX-License-Identifier: Apache-2.0
#
# Builds the embedded Tailscale helper for the Android ABIs we ship and puts it where Gradle packages it.
# Needs Go and the Android NDK. The app works without it; the "Remote over Tailscale" switch then says it is
# not available in this build.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/.." && pwd)
ndk=${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/28.2.13676358}
case "$(uname -s)" in
  Darwin) host=darwin-x86_64 ;;
  Linux) host=linux-x86_64 ;;
  *) echo "unsupported build host: $(uname -s)" >&2; exit 2 ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
build() { # abi goarch cc
  mkdir -p "$root/host/android/app/src/main/jniLibs/$1"
  (cd "$root/host/android/tsnet" && GOOS=android GOARCH=$2 CGO_ENABLED=1 CC="$bin/$3" \
    go build -trimpath -ldflags "-s -w" -o "$root/host/android/app/src/main/jniLibs/$1/libtsnet.so" .)
  echo "built $1"
}
api=33
if [ "${DDREMOTE_ANDROID12:-}" = 1 ]; then api=31; fi
build arm64-v8a arm64 "aarch64-linux-android${api}-clang"
build x86_64 amd64 "x86_64-linux-android${api}-clang"
