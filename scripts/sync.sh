#!/usr/bin/env bash
# Get the source tree to the latest WayDroid-ATV + our forks, with WayDroid-ATV's patches applied.
# Safe to rerun: projects go back to their manifest revision before the patches go on again.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"
export TERM="${TERM:-xterm}"  # their scripts call tput
jobs="${SYNC_JOBS:-$(nproc)}"

mkdir -p "$BUILD_ROOT"
cd "$BUILD_ROOT"

if [ ! -d .repo ]; then
    repo init -u https://github.com/LineageOS/android.git -b "$LINEAGE_BRANCH" --git-lfs \
        --depth=1 --no-clone-bundle
fi
repo sync -c --no-tags build/make

# WayDroid-ATV's local manifests, then ours (read in name order, so ours comes last).
rm -rf .repo/local_manifests
curl -fsSL "$WAYDROID_MANIFEST_SCRIPT" | WAYDROID_PATCH_SDK="$WAYDROID_PATCH_SDK" bash
cp "$here"/manifests/*.xml .repo/local_manifests/

# -d drops the patch commits from the last sync; --force-sync replaces projects whose remote changed.
repo sync -c -d --force-sync --no-tags --no-clone-bundle -j"$jobs"

set +u  # envsetup isn't written for nounset
. build/envsetup.sh
apply-waydroid-patches
set -u

repo manifest -r -o "$BUILD_ROOT/pinned-manifest.xml"
echo "synced; revisions in $BUILD_ROOT/pinned-manifest.xml"
