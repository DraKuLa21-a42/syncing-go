#!/usr/bin/env bash
# Збирає ядро Syncthing під Android: scripts/build-core.sh <arm64|amd64>
set -euo pipefail
arch=$1
root=$(cd "$(dirname "$0")/.." && pwd)
version=$(tr -d '[:space:]' < "$root/SYNCTHING_VERSION")
case $arch in
  arm64) abi=arm64-v8a; triple=aarch64-linux-android ;;
  amd64) abi=x86_64; triple=x86_64-linux-android ;;
  *) echo "Невідома архітектура: $arch" >&2; exit 1 ;;
esac
ndk=${ANDROID_NDK_HOME:-$ANDROID_NDK_LATEST_HOME}
src=$(mktemp -d)
git clone --quiet --depth 1 --branch "$version" https://github.com/syncthing/syncthing "$src"
cd "$src"
git apply --verbose "$root"/patches/*.patch
# Генератори запускаються на машині збірки, тому готуємо їх до ввімкнення крос-компіляції.
go run build.go assets
# checklinkname=0: бібліотека anet (перелік мереж на Android) бере внутрішню змінну пакета net.
EXTRA_LDFLAGS="-checklinkname=0" CGO_ENABLED=1 CGO_LDFLAGS="-Wl,-z,max-page-size=16384" \
  go run build.go -goos android -goarch "$arch" -no-upgrade -version "$version" \
  -cc "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/${triple}30-clang" \
  -build-out "$src/out" build syncthing
mkdir -p "$root/app/src/main/jniLibs/$abi"
"$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" -o "$root/app/src/main/jniLibs/$abi/libsyncthing.so" "$src/out"
file "$root/app/src/main/jniLibs/$abi/libsyncthing.so"
