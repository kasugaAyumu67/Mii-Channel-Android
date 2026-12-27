#!/usr/bin/env python3
###
# Extracts the game data needed by the Mii Channel build from the WAD.
#
# Usage (run from the repo root, with your own copy of the channel WAD):
#   python3 -m venv .venv && .venv/bin/pip install libWiiPy
#   .venv/bin/python tools/extract_mii_data.py "Mii Channel (World) (v6) (Channel).wad" --out data
#
# Writes:
#   data/sys/main.dol        content index 1 (checked against DOL_SHA1)
#   data/extra/content3.u8   content index 3 (U8 archive with RFL_Res.dat; unpacked later)
#
# Then zip the "data" folder so that sys/main.dol sits at the root of the zip,
# and host that zip where MII_DATA_URL can download it.
###

import argparse
import hashlib
import sys
from pathlib import Path

EXPECTED_TITLE_ID = "0001000248414341"  # HACA, Mii Channel (World)
EXPECTED_VERSION = 6
DOL_INDEX = 1
DOL_SHA1 = "5e0325b32438065bbc33fb82b755a250d93a9f9b"
EXTRA_INDEX = 3  # U8 archive with RFL_Res.dat (Mii face library)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("wad", type=Path, help="path to your copy of the Mii Channel WAD")
    parser.add_argument("--out", type=Path, default=Path("data"), help="output directory (default: data)")
    args = parser.parse_args()

    try:
        import libWiiPy
    except ImportError:
        sys.exit("libWiiPy is required: pip install libWiiPy")

    title = libWiiPy.title.Title()
    title.load_wad(args.wad.read_bytes())

    title_id = title.tmd.title_id
    if isinstance(title_id, int):
        title_id = f"{title_id:016x}"
    if title_id.lower() != EXPECTED_TITLE_ID or title.tmd.title_version != EXPECTED_VERSION:
        sys.exit(
            f"Unexpected title {title_id} v{title.tmd.title_version}, "
            f"expected {EXPECTED_TITLE_ID} v{EXPECTED_VERSION}"
        )

    dol = title.get_content_by_index(DOL_INDEX)
    digest = hashlib.sha1(dol).hexdigest()
    if digest != DOL_SHA1:
        sys.exit(f"DOL hash mismatch: {digest} != {DOL_SHA1}")
    dol_path = args.out / "sys" / "main.dol"
    dol_path.parent.mkdir(parents=True, exist_ok=True)
    dol_path.write_bytes(dol)
    print(f"Wrote {dol_path} ({len(dol)} bytes)")

    extra = title.get_content_by_index(EXTRA_INDEX)
    extra_path = args.out / "extra" / "content3.u8"
    extra_path.parent.mkdir(parents=True, exist_ok=True)
    extra_path.write_bytes(extra)
    print(f"Wrote {extra_path} ({len(extra)} bytes)")


if __name__ == "__main__":
    main()
