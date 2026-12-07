#!/usr/bin/env bash
set -euo pipefail
android_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
build_dir=${1:-"$android_dir/../../deps/build-gen-host"}
cmake -S "$android_dir/host-gen" -B "$build_dir" -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build "$build_dir" --target gen --parallel "${ASEPRITE_BUILD_JOBS:-2}"
printf 'Host generator: %s/bin/gen\n' "$build_dir"
