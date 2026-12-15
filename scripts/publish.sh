#!/usr/bin/env bash
# Publish a build: a GitHub release with its files, then the OTA channel that Waydroid reads.
#
#   publish.sh DIST    DIST: the folder package.sh made, named by its date and time
#
# Needs gh, signed in with access to the repository.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"

repo="${GITHUB_REPOSITORY:-recess-games/android-image}"
[ $# -eq 1 ] && [ -d "$1" ] || { echo "usage: publish.sh DIST" >&2; exit 2; }
dist="$(realpath "$1")"
stamp="$(basename "$dist")"
[[ "$stamp" =~ ^[0-9]{8}-[0-9]{4}$ ]] || {
    echo "$dist: not named like a build (YYYYMMDD-HHMM)" >&2; exit 1; }
tag="lineage-$LINEAGE_VERSION-$stamp"
(cd "$dist" && sha256sum -c SHA256SUMS)

# The release first: the channel must never point to files that aren't there.
gh release create "$tag" "$dist"/*.zip "$dist/SHA256SUMS" "$dist/pinned-manifest.xml" \
    --repo "$repo" --title "$tag" --notes "Built from the revisions in pinned-manifest.xml."

work="$(mktemp -d)"
ota="$work/ota"
cleanup() {
    git -C "$here" worktree remove --force "$ota" 2>/dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT
if git -C "$here" ls-remote --exit-code --heads origin ota >/dev/null; then
    git -C "$here" fetch -q --depth=1 origin ota
    git -C "$here" worktree add -q --detach "$ota" FETCH_HEAD
else
    git -C "$here" worktree add -q --detach "$ota"
    git -C "$ota" checkout -q --orphan ota-new
    git -C "$ota" rm -rfq .
fi
"$here/scripts/ota.py" "$ota" "$dist" "https://github.com/$repo/releases/download/$tag"
touch "$ota/.nojekyll"
git -C "$ota" add -A
git -C "$ota" commit -qm "ota: $tag"
git -C "$ota" push -q origin HEAD:refs/heads/ota
echo "published $tag"
