#!/usr/bin/env bash
# Build the system and vendor images in the synced tree, with vendor/recess as it is in this repo,
# signed with the keys in $KEYS_DIR. ALLOW_TEST_KEYS=1 builds without them, signed with Android's
# public test keys: for trying things out only, never for a release.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"

"$here/scripts/mesa-tools.sh"

# What Recess adds (recess.mk). Not a repo project: sync leaves it alone, and it's copied here.
# Only files whose content changed are written (-c, no -t): a new timestamp alone would make the
# build analyse the whole tree again, and sign every app again for the keys below.
update() { rsync -rc --delete "$@"; }
update "$here/vendor/recess/" "$BUILD_ROOT/vendor/recess/"
grep -q vendor/recess/recess.mk "$BUILD_ROOT/device/waydroid/waydroid/device.mk" || {
    echo "the tree doesn't have our device patch: run scripts/sync.sh" >&2; exit 1; }

# LineageOS's config includes vendor/lineage-priv/keys/keys.mk if it's there.
keys="$BUILD_ROOT/vendor/lineage-priv/keys"
if [ -f "$KEYS_DIR/releasekey.pk8" ]; then
    (umask 077; mkdir -p "$keys"
     update --include='*.pk8' --include='*.x509.pem' --exclude='*' "$KEYS_DIR/" "$keys/")
    line="PRODUCT_DEFAULT_DEV_CERTIFICATE := vendor/lineage-priv/keys/releasekey"
    [ "$(cat "$keys/keys.mk" 2>/dev/null)" = "$line" ] || echo "$line" > "$keys/keys.mk"
elif [ "${ALLOW_TEST_KEYS:-}" = 1 ]; then
    rm -rf "$keys"
    echo "WARNING: signing with Android's public test keys: don't publish this build" >&2
else
    echo "no signing keys in $KEYS_DIR: run scripts/make-keys.sh (or set ALLOW_TEST_KEYS=1)" >&2
    exit 1
fi

cd "$BUILD_ROOT"
# These end up in the image, instead of the build machine's own user and host name.
export BUILD_USERNAME=recess BUILD_HOSTNAME=recess
export USE_CCACHE=1
export CCACHE_EXEC="${CCACHE_EXEC:-$(command -v ccache)}"
export SOONG_BUILD_GOGC="${SOONG_BUILD_GOGC:-50}"

set +u
. build/envsetup.sh
lunch "$LUNCH_TARGET"
set -u
m systemimage vendorimage -j"${BUILD_JOBS:-$(nproc)}"
echo "built in $ANDROID_PRODUCT_OUT"
