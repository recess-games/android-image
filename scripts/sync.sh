#!/usr/bin/env bash
# Get the source tree to the latest WayDroid-ATV + our forks, with our patches and theirs applied.
# Safe to rerun: projects go back to their manifest revision before the patches go on again.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"
export TERM="${TERM:-xterm}"  # their scripts call tput
# android.googlesource.com rate-limits each address (HTTP 429, RESOURCE_EXHAUSTED): 16 parallel
# fetches hit it on a first sync, 4 didn't and were almost as fast.
jobs="${SYNC_JOBS:-4}"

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

# Their script applies every patch in its folder, so ours go in there for the run: a file at the
# same path replaces theirs, a new one is added. Their folder goes back as it was afterwards.
theirs=vendor/extra/waydroid-patches/base-patches-$WAYDROID_PATCH_SDK
restore() { git -C vendor/extra checkout -q -- . && git -C vendor/extra clean -qfd; }
restore
cp -r "$here/patches/." "$theirs/"

set +u  # envsetup isn't written for nounset
. build/envsetup.sh
status=0
apply-waydroid-patches || status=$?
set -u
restore
[ "$status" -eq 0 ] || exit "$status"
"$here/scripts/mesa-source.sh"

repo manifest -r -o "$BUILD_ROOT/pinned-manifest.xml"
echo "synced; revisions in $BUILD_ROOT/pinned-manifest.xml"
