#!/usr/bin/env bash
# Downloads the Linux engine (proot from Termux packages) and the Alpine Linux image,
# and puts them where the Android build picks them up:
#   app/src/main/jniLibs/<abi>/libproot.so, libproot-loader*.so, libtalloc.so
#   app/src/main/assets/linux/alpine-<abi>.tar.gz
# Needs: curl, ar (binutils), tar with xz, patchelf.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
JNI="$ROOT/app/src/main/jniLibs"
ASSETS="$ROOT/app/src/main/assets/linux"
TERMUX=https://packages.termux.dev/apt/termux-main
ALPINE=https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$ASSETS"

fetch_deb() { # <termux-arch> <package>
  local arch=$1 pkg=$2 idx="$WORK/Packages-$1"
  [ -f "$idx" ] || curl -fsSL --retry 3 "$TERMUX/dists/stable/main/binary-$arch/Packages" -o "$idx"
  local file
  file=$(awk -v p="$pkg" '$1=="Package:"{cur=$2} cur==p && $1=="Filename:"{print $2; exit}' "$idx")
  [ -n "$file" ] || { echo "Termux package '$pkg' not found for $arch" >&2; exit 1; }
  echo "  $pkg ($arch): $file"
  curl -fsSL --retry 3 "$TERMUX/$file" -o "$WORK/$pkg-$arch.deb"
  mkdir -p "$WORK/x-$arch"
  ( cd "$WORK/x-$arch" && ar x "../$pkg-$arch.deb" && tar xf data.tar.* && rm -f data.tar.* control.tar.* debian-binary )
}

#        android-abi  termux-arch  alpine-arch
for row in "arm64-v8a aarch64 aarch64" "armeabi-v7a arm armv7"; do
  read -r abi tarch aarch <<< "$row"
  echo "== $abi"
  fetch_deb "$tarch" proot
  fetch_deb "$tarch" libtalloc
  fetch_deb "$tarch" libandroid-shmem
  P="$WORK/x-$tarch/data/data/com.termux/files/usr"
  mkdir -p "$JNI/$abi"
  cp "$P/bin/proot" "$JNI/$abi/libproot.so"
  cp "$P/libexec/proot/loader" "$JNI/$abi/libproot-loader.so"
  if [ -f "$P/libexec/proot/loader32" ]; then cp "$P/libexec/proot/loader32" "$JNI/$abi/libproot-loader32.so"; fi
  cp -L "$(ls "$P"/lib/libtalloc.so* | head -1)" "$JNI/$abi/libtalloc.so"
  # Android only installs files named lib*.so, so point proot at that name
  for need in $(readelf -d "$JNI/$abi/libproot.so" | sed -n 's/.*NEEDED.*\[\(libtalloc[^]]*\)\].*/\1/p'); do
    patchelf --replace-needed "$need" libtalloc.so "$JNI/$abi/libproot.so"
  done
  patchelf --set-soname libtalloc.so "$JNI/$abi/libtalloc.so"
  cp -L "$(ls "$P"/lib/libandroid-shmem.so* | head -1)" "$JNI/$abi/libandroid-shmem.so"
  # Every non-system library proot needs must be bundled
  for lib in "$JNI/$abi"/*.so; do echo "  $(basename "$lib") needs: $(readelf -d "$lib" 2>/dev/null | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p' | tr '\n' ' ')"; done
  for need in $(readelf -d "$JNI/$abi/libproot.so" "$JNI/$abi/libtalloc.so" "$JNI/$abi/libandroid-shmem.so" | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p' | sort -u); do
    case "$need" in libc.so|libdl.so|libm.so|liblog.so) ;; *) [ -f "$JNI/$abi/$need" ] || { echo "missing library $need for $abi" >&2; exit 1; } ;; esac
  done
  patchelf --remove-rpath "$JNI/$abi/libproot.so" || true
  readelf -d "$JNI/$abi/libproot.so" | grep -E "NEEDED|RPATH|RUNPATH" || true
  ls -l "$JNI/$abi"

  f=$(curl -fsSL --retry 3 "$ALPINE/$aarch/latest-releases.yaml" | grep -o "alpine-minirootfs-[0-9.]*-$aarch\.tar\.gz" | head -1)
  [ -n "$f" ] || { echo "Alpine minirootfs not found for $aarch" >&2; exit 1; }
  echo "  alpine: $f"
  curl -fsSL --retry 3 "$ALPINE/$aarch/$f" -o "$ASSETS/alpine-$abi.tar.gz"
done
ls -l "$ASSETS"
