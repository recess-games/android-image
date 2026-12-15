#!/usr/bin/env python3
"""Add a release's images to Waydroid's OTA channel files.

Waydroid reads <system channel>/lineage/waydroid_<arch>/<SYSTEM_TYPE>.json and
<vendor channel>/waydroid_<arch>/<VENDOR_TYPE>.json, takes the first entry, and installs it when
its datetime is newer than the installed one, checking the zip's sha256 against `id`.

    ota.py <channel dir> <dist dir> <release download url>
"""

import hashlib
import json
import sys
import time
from pathlib import Path

KEEP = 5  # entries kept per file, newest first


def config(path: Path) -> dict[str, str]:
    values = {}
    for line in path.read_text().splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, _, value = line.partition("=")
            values[key] = value.strip('"')
    return values


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def add(channel_file: Path, zip_path: Path, romtype: str, version: str, url: str, now: int):
    data = json.loads(channel_file.read_text()) if channel_file.exists() else {"response": []}
    entries = [e for e in data["response"] if e["filename"] != zip_path.name]
    entries.insert(
        0,
        {
            "datetime": now,
            "filename": zip_path.name,
            "id": sha256(zip_path),
            "romtype": romtype,
            "size": zip_path.stat().st_size,
            "url": f"{url}/{zip_path.name}",
            "version": version,
        },
    )
    entries.sort(key=lambda e: -e["datetime"])
    channel_file.parent.mkdir(parents=True, exist_ok=True)
    channel_file.write_text(json.dumps({"response": entries[:KEEP]}, indent=2) + "\n")


def main() -> int:
    if len(sys.argv) != 4:
        print(__doc__, file=sys.stderr)
        return 2
    channel, dist, url = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3].rstrip("/")
    cfg = config(Path(__file__).resolve().parent.parent / "config.env")
    arch, version = cfg["ARCH"], cfg["LINEAGE_VERSION"]
    now = int(time.time())
    for kind, romtype, subdir in (
        ("system", cfg["SYSTEM_TYPE"], channel / "system" / "lineage" / f"waydroid_{arch}"),
        ("vendor", cfg["VENDOR_TYPE"], channel / "vendor" / f"waydroid_{arch}"),
    ):
        zips = list(dist.glob(f"*-{romtype}-waydroid_{arch}-{kind}.zip"))
        if len(zips) != 1:
            print(f"expected one {kind} zip in {dist}, found {len(zips)}", file=sys.stderr)
            return 1
        add(subdir / f"{romtype}.json", zips[0], romtype, version, url, now)
    return 0


if __name__ == "__main__":
    sys.exit(main())
