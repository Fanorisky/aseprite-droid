#!/usr/bin/env bash
set -euo pipefail
android_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
skia_dir=${1:-"$android_dir/../../deps/skia"}
ndk_dir=${2:-${ANDROID_NDK_HOME:-}}
skia_tag=$(tr -d '[:space:]' < "$android_dir/../laf/misc/skia-tag.txt")
if [[ -z "$ndk_dir" || ! -f "$ndk_dir/source.properties" ]]; then
  printf 'Pass the Android NDK directory as argument 2 or ANDROID_NDK_HOME.\n' >&2
  exit 1
fi
if [[ ! -d "$skia_dir/.git" ]]; then
  git clone --depth 1 --single-branch --branch "$skia_tag" https://github.com/aseprite/skia.git "$skia_dir"
fi
skia_dir=$(cd -- "$skia_dir" && pwd)
ndk_dir=$(cd -- "$ndk_dir" && pwd)
expected_commit=$(git -C "$skia_dir" rev-parse "$skia_tag^{commit}")
if [[ $(git -C "$skia_dir" rev-parse HEAD) != "$expected_commit" ]]; then
  printf 'Skia checkout must be pinned to %s.\n' "$skia_tag" >&2
  exit 1
fi
cd -- "$skia_dir"
python3 tools/git-sync-deps
IFS=',' read -ra target_abis <<< "${ASEPRITE_ABIS:-arm64-v8a,x86_64}"
for abi in "${target_abis[@]}"; do
  case "$abi" in
    arm64-v8a) cpu=arm64 ;;
    x86_64) cpu=x64 ;;
    *) printf 'Unsupported ABI: %s\n' "$abi" >&2; exit 1 ;;
  esac
  bin/gn gen "out/Android-$cpu" --args="
    target_os=\"android\" target_cpu=\"$cpu\"
    ndk=\"$ndk_dir\" ndk_api=26
    is_debug=false is_official_build=true
    skia_use_gl=true skia_use_vulkan=false
    skia_use_system_expat=false skia_use_system_icu=false
    skia_use_system_libjpeg_turbo=false skia_use_system_libpng=false
    skia_use_system_libwebp=false skia_use_system_zlib=false
    skia_use_freetype=true skia_use_harfbuzz=true
    skia_use_system_freetype2=false skia_use_system_harfbuzz=false
    skia_enable_pdf=false skia_use_dng_sdk=false
    extra_cflags_cc=[\"-frtti\"]
    extra_ldflags=[\"-Wl,-z,max-page-size=16384\"]"
  ninja -C "out/Android-$cpu" -j "${ASEPRITE_BUILD_JOBS:-2}" skia modules
done
