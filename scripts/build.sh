#!/usr/bin/env bash
# Build the system and vendor images in the synced tree.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"

cd "$BUILD_ROOT"
export USE_CCACHE=1
export CCACHE_EXEC="${CCACHE_EXEC:-$(command -v ccache)}"

set +u
. build/envsetup.sh
lunch "$LUNCH_TARGET"
set -u
m systemimage vendorimage -j"${BUILD_JOBS:-$(nproc)}"
echo "built in $ANDROID_PRODUCT_OUT"
