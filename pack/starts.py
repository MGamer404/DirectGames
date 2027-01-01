#!/usr/bin/env python3
"""Lets Wine's 32-bit functions begin as those of Windows do.

    starts.py FOLDER      e.g. wine/lib/wine/i386-windows
    starts.py --test

Functions that programs may put themselves in front of begin with five bytes that are free for it. In
Windows they say "mov edi,edi; push ebp; mov ebp,esp" (8B FF 55 8B EC). Our compiler writes the same
with other bytes (66 90 55 89 E5). Programs that only know what Windows has then give up: the start
program of Counter-Strike: Global Offensive says "Kernel open file call failed". Only exported
functions are looked at, and only these five bytes change.
"""
import struct, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from label import checksum

OURS, WINDOWS = bytes.fromhex("66905589e5"), bytes.fromhex("8bff558bec")


def started(d):
    """The file with such starts, and how many there were."""
    d = bytearray(d)
    pe = struct.unpack_from("<I", d, 0x3C)[0]
    machine, count, _, _, _, wide = struct.unpack_from("<HHIIIH", d, pe + 4)
    opt = pe + 24
    if machine != 0x14C or struct.unpack_from("<H", d, opt)[0] != 0x10B or struct.unpack_from("<I", d, opt + 92)[0] < 1:
        return bytes(d), 0
    parts = [struct.unpack_from("<IIII", d, opt + wide + 40 * i + 8) for i in range(count)]
    rva, size = struct.unpack_from("<II", d, opt + 96)

    def at(r):
        return next((p[3] + r - p[1] for p in parts if p[1] <= r < p[1] + p[2]), None)

    table = at(rva) if rva else None
    if table is None:
        return bytes(d), 0
    functions, n = at(struct.unpack_from("<I", d, table + 28)[0]), struct.unpack_from("<I", d, table + 20)[0]
    done = 0
    for r in set(struct.unpack_from(f"<{n}I", d, functions)) if n and functions is not None else ():
        o = at(r) if r and not rva <= r < rva + size else None  # those inside the table are names of functions elsewhere
        if o is not None and d[o:o + 5] == OURS:
            d[o:o + 5] = WINDOWS
            done += 1
    if done:
        struct.pack_into("<I", d, opt + 64, checksum(d, opt + 64))
    return bytes(d), done


def main(folder):
    files = functions = 0
    for f in sorted(Path(folder).iterdir()):
        if f.is_symlink() or not f.is_file() or f.open("rb").read(2) != b"MZ":
            continue
        d, n = started(f.read_bytes())
        if n:
            f.write_bytes(d)
            files, functions = files + 1, functions + n
    print(f"{functions} functions in {files} files begin as in Windows")
    for name, n in (("kernelbase.dll", 1), ("user32.dll", 1)):
        d = (Path(folder) / name).read_bytes()
        if started(d)[1]:
            sys.exit(f"{name} still has the other start")


def test():
    """A file with four exports: one of ours, one as in Windows, one plain, one that is a name only."""
    code = OURS + b"\xc3" * 11 + WINDOWS + b"\xc3" * 11 + b"\x55" + OURS + b"\xc3" * 10
    table = struct.pack("<IIHHIIIIIII", 0, 0, 0, 0, 0, 1, 4, 0, 0x2028, 0, 0) + struct.pack("<4I", 0x1000, 0x1010, 0x1020, 0x2038) + OURS + b"\0" * 3
    d = bytearray(0x600)
    d[0:2] = b"MZ"; struct.pack_into("<I", d, 0x3C, 0x40)
    struct.pack_into("<4sHHIIIHH", d, 0x40, b"PE\0\0", 0x14C, 2, 0, 0, 0, 224, 0x2102)
    struct.pack_into("<H", d, 0x58, 0x10B); struct.pack_into("<I", d, 0x58 + 92, 16); struct.pack_into("<II", d, 0x58 + 96, 0x2000, len(table))
    for i, (r, o) in enumerate(((0x1000, 0x200), (0x2000, 0x400))):
        struct.pack_into("<8sIIII", d, 0x58 + 224 + 40 * i, b".x", 0x200, r, 0x200, o)
    d[0x200:0x200 + len(code)] = code; d[0x400:0x400 + len(table)] = table
    new, n = started(d)
    assert n == 1 and new[0x200:0x205] == WINDOWS and new[0x205:0x400] == d[0x205:0x400] and new[0x400:] == d[0x400:], n
    assert started(new) == (new, 0)
    print("ok")


if __name__ == "__main__":
    test() if sys.argv[1:] == ["--test"] else main(sys.argv[1])
