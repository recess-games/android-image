#!/usr/bin/env bash
# Zip the built images the way Waydroid's OTA expects (system.img / vendor.img at the zip's root,
# named like WayDroid-ATV's), into $DIST_DIR/<stamp>/. Prints that directory.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$here/config.env"

out="$BUILD_ROOT/out/target/product/waydroid_$ARCH"
stamp="${STAMP:-$(date -u +%Y%m%d-%H%M)}"
dest="$DIST_DIR/$stamp"
mkdir -p "$dest"

for img in system vendor; do
    [ -f "$out/$img.img" ] || { echo "missing $out/$img.img: build first" >&2; exit 1; }
done
# Raw images only: Waydroid can't read Android sparse images (magic 3aff26ed).
for img in system vendor; do
    if [ "$(head -c4 "$out/$img.img" | od -An -tx4 | tr -d ' ')" = "ed26ff3a" ]; then
        simg2img "$out/$img.img" "$out/$img.raw.img" && mv "$out/$img.raw.img" "$out/$img.img"
    fi
done

date="${stamp%%-*}"
system_zip="lineage-$LINEAGE_VERSION-$date-$SYSTEM_TYPE-waydroid_$ARCH-system.zip"
vendor_zip="lineage-$LINEAGE_VERSION-$date-$VENDOR_TYPE-waydroid_$ARCH-vendor.zip"
(cd "$out" && zip -q -1 "$dest/$system_zip" system.img && zip -q -1 "$dest/$vendor_zip" vendor.img)
cp "$BUILD_ROOT/pinned-manifest.xml" "$dest/"
(cd "$dest" && sha256sum ./*.zip > SHA256SUMS)
ln -sfn "$dest" "$DIST_DIR/latest"
echo "$dest"
