#!/usr/bin/env python3
###
# Extracts the game data needed by the Mii Channel build from the WAD.
#
# Usage (run from the repo root, with your own copy of the channel WAD):
#   python3 -m venv .venv && .venv/bin/pip install libWiiPy
#   .venv/bin/python tools/extract_mii_data.py "Mii Channel (World) (v6) (Channel).wad" --out data
#
# Writes:
#   data/sys/main.dol                              content index 1 (checked against DOL_SHA1)
#   data/nand/shared2/menu/FaceLib/RFL_Res.dat     unpacked from content index 3 (U8 archive)
#
# The CI job copies data/nand into the run folder next to the executable.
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
RFL_RES_NAME = "RFL_Res.dat"
# Where the runtime expects it inside the NAND (/shared2/menu/FaceLib/RFL_Res.dat).
FACELIB_DIRS = ["shared2/menu/FaceLib"]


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
    rfl = read_u8_file(extra, RFL_RES_NAME)
    for rel in FACELIB_DIRS:
        rfl_path = args.out / "nand" / rel / RFL_RES_NAME
        rfl_path.parent.mkdir(parents=True, exist_ok=True)
        rfl_path.write_bytes(rfl)
        print(f"Wrote {rfl_path} ({len(rfl)} bytes)")


def read_u8_file(archive: bytes, name: str) -> bytes:
    """Returns the bytes of the first file called `name` in a U8 archive."""
    if archive[:4] != b"U\xaa8-":
        sys.exit("content 3 is not a U8 archive")
    root = int.from_bytes(archive[4:8], "big")
    node_count = int.from_bytes(archive[root + 8 : root + 12], "big")
    names = root + node_count * 12
    for i in range(node_count):
        node = archive[root + i * 12 : root + i * 12 + 12]
        is_file = node[0] == 0
        name_off = int.from_bytes(node[1:4], "big")
        end = archive.index(b"\0", names + name_off)
        if is_file and archive[names + name_off : end].decode() == name:
            data_off = int.from_bytes(node[4:8], "big")
            size = int.from_bytes(node[8:12], "big")
            return archive[data_off : data_off + size]
    sys.exit(f"{name} not found in U8 archive")


if __name__ == "__main__":
    main()
