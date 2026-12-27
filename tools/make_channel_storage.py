#!/usr/bin/env python3
###
# Builds a Wii storage folder that holds only the Mii Channel, from your copy of its WAD.
# Zontex's translator reads a title from a storage folder, the way a Wii keeps it in NAND:
#   <out>/title/00010002/48414341/content/title.tmd and <content id>.app
#   <out>/shared2/menu/FaceLib/RFL_Res.dat (the Mii face library, from content index 3)
#
# Usage (repo root, with a WAD you own):
#   python3 -m venv .venv && .venv/bin/pip install libWiiPy
#   .venv/bin/python tools/make_channel_storage.py "Mii Channel (World) (v6) (Channel).wad" --out storage
#
# The output holds game data. Never commit it, upload it as an artifact, or print it in logs.
###

import argparse
import hashlib
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from extract_mii_data import DOL_INDEX, DOL_SHA1, EXPECTED_TITLE_ID, EXPECTED_VERSION, EXTRA_INDEX, RFL_RES_NAME, read_u8_file  # noqa: E402

TITLE_DIR = Path("title/00010002/48414341")
TMD_HEADER_BYTES = 0x1E4  # RSA-2048 TMD: the content records follow the header
TMD_CONTENT_BYTES = 36


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("wad", type=Path)
    parser.add_argument("--out", type=Path, default=Path("storage"))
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
        sys.exit(f"Unexpected title {title_id} v{title.tmd.title_version}")

    content_dir = args.out / TITLE_DIR / "content"
    content_dir.mkdir(parents=True, exist_ok=True)
    (args.out / TITLE_DIR / "data").mkdir(exist_ok=True)
    (content_dir / "title.tmd").write_bytes(title.tmd.dump())

    # Shared contents (type bit 0x8000) live in /shared1, named by a short id and listed in
    # /shared1/content.map as an 8-byte name then the 20-byte SHA-1 of the content.
    tmd = title.tmd.dump()
    shared_map = bytearray()
    for position, record in enumerate(title.tmd.content_records):
        data = title.get_content_by_index(record.index)
        if record.index == DOL_INDEX and hashlib.sha1(data).hexdigest() != DOL_SHA1:
            sys.exit("DOL hash mismatch")
        record_at = TMD_HEADER_BYTES + position * TMD_CONTENT_BYTES
        content_type = int.from_bytes(tmd[record_at + 6 : record_at + 8], "big")
        if content_type & 0x8000:
            digest = hashlib.sha1(data).digest()
            if digest != tmd[record_at + 16 : record_at + 36]:
                sys.exit(f"Shared content {record.index} doesn't match its TMD hash")
            name = digest.hex()[:8].upper()
            shared_path = args.out / "shared1" / f"{name}.app"
            shared_path.parent.mkdir(parents=True, exist_ok=True)
            shared_path.write_bytes(data)
            shared_map += name.encode().ljust(8, b"\0") + digest
            print(f"Wrote shared1/{shared_path.name} ({len(data)} bytes)")
            continue
        path = content_dir / f"{record.content_id:08x}.app"
        path.write_bytes(data)
        print(f"Wrote {path.name} ({len(data)} bytes)")
    (args.out / "shared1" / "content.map").write_bytes(bytes(shared_map))

    rfl = read_u8_file(title.get_content_by_index(EXTRA_INDEX), RFL_RES_NAME)
    rfl_path = args.out / "shared2/menu/FaceLib" / RFL_RES_NAME
    rfl_path.parent.mkdir(parents=True, exist_ok=True)
    rfl_path.write_bytes(rfl)
    print(f"Wrote storage for {title_id} in {args.out}")


if __name__ == "__main__":
    main()
