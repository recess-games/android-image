#!/usr/bin/env bash
# Build mesa_clc and vtn_bindgen2 for this machine: the image's Mesa is configured to find them
# installed (-Dmesa-clc=system). They have to match its source, so they're rebuilt when it changes.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"

mesa="$BUILD_ROOT/external/mesa3d"
bin="$HOME/.cargo/bin"  # the first place Mesa's Android makefile looks for tools
stamp="$bin/.mesa-tools"
tree="$(git -C "$mesa" rev-parse 'HEAD^{tree}')"
if [ -x "$bin/mesa_clc" ] && [ -x "$bin/vtn_bindgen2" ] && [ "$(cat "$stamp" 2>/dev/null)" = "$tree" ]; then
    exit 0
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git -C "$mesa" archive HEAD | tar x --one-top-level="$work/src"
PATH="/usr/lib/llvm-19/bin:$PATH" meson setup "$work/build" "$work/src" --buildtype=release \
    -Dgallium-drivers= -Dvulkan-drivers= -Dplatforms= -Dglx=disabled -Degl=disabled -Dgbm=disabled \
    -Dopengl=false -Dgles1=disabled -Dgles2=disabled -Dgallium-va=disabled -Dllvm=enabled \
    -Dmesa-clc=enabled -Dinstall-mesa-clc=true
ninja -C "$work/build" src/compiler/clc/mesa_clc src/compiler/spirv/vtn_bindgen2
install -m 755 "$work/build/src/compiler/clc/mesa_clc" "$work/build/src/compiler/spirv/vtn_bindgen2" "$bin/"
echo "$tree" > "$stamp"
