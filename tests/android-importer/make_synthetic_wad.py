#!/usr/bin/env python3
"""Builds a SYNTHETIC Wii WAD (not Nintendo data) to test the importer offline.

It uses a made-up common key and made-up contents, with the same layout as a retail WAD:
header 0x20, certificate chain, ticket (title key encrypted with the common key), TMD
(content records with SHA-1), contents encrypted with the title key. Also writes ZIPs.

Usage: python3 make_synthetic_wad.py OUTDIR
"""
import hashlib
import os
import random
import struct
import sys
import zipfile

from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

COMMON_KEY = bytes(range(16))  # test key, not a real one
TITLE_ID = bytes.fromhex("0001000100000001")
TITLE_VERSION = 7
ALIGN = 0x40


def align(n):
    return (n + ALIGN - 1) & ~(ALIGN - 1)


def aes_cbc(key, iv, data, encrypt):
    c = Cipher(algorithms.AES(key), modes.CBC(iv))
    op = c.encryptor() if encrypt else c.decryptor()
    return op.update(data) + op.finalize()


def u8_archive(files):
    """files: list of (name, bytes). Builds a minimal U8 archive with one root directory."""
    root = 0x20
    node_count = 1 + len(files)
    names_off = root + node_count * 12
    names = bytearray(b"\0")  # root name is empty
    name_offsets = []
    for name, _ in files:
        name_offsets.append(len(names))
        names += name.encode() + b"\0"
    data_start = align(names_off + len(names))
    data = bytearray()
    entries = []
    for (name, blob), _ in zip(files, name_offsets):
        off = data_start + len(data)
        data += blob
        data += b"\0" * (align(len(data)) - len(data))
        entries.append(off)
    nodes = bytearray()
    nodes += struct.pack(">B3sII", 1, (0).to_bytes(3, "big"), 0, node_count)
    for (name, blob), noff, doff in zip(files, name_offsets, entries):
        nodes += struct.pack(">B3sII", 0, noff.to_bytes(3, "big"), doff, len(blob))
    body = bytearray(0x20)
    body[0:4] = b"U\xaa8-"
    struct.pack_into(">I", body, 4, root)
    body += nodes
    body += names
    body += b"\0" * (data_start - len(body))
    body += data
    return bytes(body)


def build_wad(dol, rfl, other_content):
    contents = {
        1: dol,
        2: other_content,
        3: u8_archive([("other.bin", b"not the one" * 10), ("RFL_Res.dat", rfl)]),
    }
    title_key = random.Random(42).randbytes(16)

    # Contents: padded to 0x40 and encrypted with the title key, IV = index (BE16) + zeros.
    data = bytearray()
    records = []
    for index in sorted(contents):
        plain = contents[index]
        padded = plain + b"\0" * (align(len(plain)) - len(plain))
        iv = struct.pack(">H", index) + b"\0" * 14
        data += aes_cbc(title_key, iv, padded, encrypt=True)
        records.append((index, len(plain), hashlib.sha1(plain).digest()))

    # TMD: 0x1E4 bytes of header, then 36-byte records.
    tmd = bytearray(0x1E4 + 36 * len(records))
    tmd[0x18C:0x194] = TITLE_ID
    struct.pack_into(">H", tmd, 0x1DC, TITLE_VERSION)
    struct.pack_into(">H", tmd, 0x1DE, len(records))
    for i, (index, size, sha) in enumerate(records):
        base = 0x1E4 + 36 * i
        struct.pack_into(">IHHQ", tmd, base, i, index, 0, size)
        tmd[base + 16:base + 36] = sha

    # Ticket: 0x2A4 bytes; title key encrypted with the common key, IV = title id + zeros.
    ticket = bytearray(0x2A4)
    ticket[0x1BF:0x1CF] = aes_cbc(COMMON_KEY, TITLE_ID + b"\0" * 8, title_key, encrypt=True)
    ticket[0x1DC:0x1E4] = TITLE_ID
    ticket[0x1F1] = 0

    cert = b"\0" * 0xA00
    header = struct.pack(">IHHIIIII", 0x20, 0x4973, 0, len(cert), 0, len(ticket), len(tmd), len(data))
    header += b"\0" * (0x20 - len(header))

    out = bytearray(header)
    out += b"\0" * (align(len(header)) - len(header))  # header is aligned to 0x40 too
    out += cert + b"\0" * (align(len(cert)) - len(cert))
    out += ticket + b"\0" * (align(len(ticket)) - len(ticket))
    out += tmd + b"\0" * (align(len(tmd)) - len(tmd))
    out += data
    return bytes(out), dict(title_id=TITLE_ID.hex(), version=TITLE_VERSION)


def main():
    outdir = sys.argv[1]
    os.makedirs(outdir, exist_ok=True)
    rng = random.Random(7)
    dol = bytes(rng.randrange(256) for _ in range(5000))
    rfl = bytes(rng.randrange(256) for _ in range(777))
    other = b"junk content that must be skipped" * 3

    wad, info = build_wad(dol, rfl, other)
    with open(os.path.join(outdir, "test.wad"), "wb") as f:
        f.write(wad)
    with open(os.path.join(outdir, "boot.dol"), "wb") as f:
        f.write(dol)
    with open(os.path.join(outdir, "RFL_Res.dat"), "wb") as f:
        f.write(rfl)

    with zipfile.ZipFile(os.path.join(outdir, "extracted.zip"), "w") as z:
        z.writestr("boot.dol", dol)
        z.writestr("nand/shared2/menu/FaceLib/RFL_Res.dat", rfl)
    with zipfile.ZipFile(os.path.join(outdir, "with_wad.zip"), "w") as z:
        z.writestr("folder/test.wad", wad)

    with open(os.path.join(outdir, "expected.properties"), "w") as f:
        f.write(f"key={COMMON_KEY.hex()}\n")
        f.write(f"title_id={info['title_id']}\n")
        f.write(f"version={info['version']}\n")
        f.write(f"dol_sha1={hashlib.sha1(dol).hexdigest()}\n")
    print("OK", outdir, len(wad), "bytes WAD")


if __name__ == "__main__":
    main()
