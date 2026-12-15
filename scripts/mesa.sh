#!/usr/bin/env bash
# Build only Mesa, in the already built tree, with our patches: for dev.sh mesa. The next
# scripts/sync.sh puts the tree back to what the manifests say.
#   mesa.sh [BRANCH]
#       BRANCH    of WayDroid-ATV/android_external_mesa3d; their default one if not given
# MESA_VERSION and MESA_CLANG in the environment replace those in config.env (empty: the branch's
# version, the tree's compiler), to find out which one broke something.
# The files that changed go to $DIST_DIR/mesa/, at their place in the image.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"
branch="${1:-lineage-18.1}"

mesa="$BUILD_ROOT/external/mesa3d"
git -C "$mesa" am --abort 2>/dev/null || true
git -C "$mesa" fetch --depth=1 https://github.com/WayDroid-ATV/android_external_mesa3d "refs/heads/$branch"
git -C "$mesa" checkout -q -f --detach FETCH_HEAD
git -C "$mesa" clean -qfd
git -C "$mesa" -c user.name="recess builder" -c user.email=builder@localhost am -q \
    "$here"/patches/external/mesa3d/*.patch
MESA_EXACT=1 "$here/scripts/mesa-source.sh"
"$here/scripts/mesa-tools.sh"

cd "$BUILD_ROOT"
export USE_CCACHE=1 CCACHE_EXEC="${CCACHE_EXEC:-$(command -v ccache)}" TERM="${TERM:-xterm}"
set +u
. build/envsetup.sh
lunch "$LUNCH_TARGET"
set -u
# What Mesa installed in the last build, named one by one: nothing else gets built.
files=()
for lib in lib lib64; do
    for f in dri_gbm.so libgallium_dri.so libgbm_mesa.so egl/libEGL_mesa.so \
             egl/libGLESv1_CM_mesa.so egl/libGLESv2_mesa.so hw/vulkan.radeon.so \
             hw/vulkan.intel.so hw/vulkan.intel_hasvk.so hw/vulkan.lvp.so \
             hw/vulkan.nouveau.so hw/vulkan.virtio.so; do
        [ ! -f "$ANDROID_PRODUCT_OUT/vendor/$lib/$f" ] || files+=("vendor/$lib/$f")
    done
done
files+=(vendor/etc/drirc)
m -j"${BUILD_JOBS:-$(nproc)}" "${files[@]/#/${ANDROID_PRODUCT_OUT#"$BUILD_ROOT/"}/}"

rm -rf "$DIST_DIR/mesa"; mkdir -p "$DIST_DIR/mesa"
(cd "$ANDROID_PRODUCT_OUT" && cp --parents "${files[@]}" "$DIST_DIR/mesa/")
echo "$(cat "$mesa/VERSION")${MESA_CLANG:+ ($MESA_CLANG)}" > "$DIST_DIR/mesa/VERSION"
echo "Mesa $(cat "$DIST_DIR/mesa/VERSION") is in $DIST_DIR/mesa"
