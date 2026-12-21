"""Build optional release assets from signed wa-aqimu-al-salah-X.Y.Z.apk files."""
from pathlib import Path
from struct import pack, unpack_from
from zipfile import ZipFile
import argparse
import re


def ranges(path, data):
    with ZipFile(path) as apk:
        for entry in apk.infolist():
            if entry.compress_size < 64:
                continue
            offset = entry.header_offset
            name, extra = unpack_from("<HH", data, offset + 26)
            start = offset + 30 + name + extra
            yield entry.filename, (start, start + entry.compress_size)


def build(base, target, output):
    version = re.fullmatch(r"wa-aqimu-al-salah-(\d+\.\d+\.\d+)\.apk", base.name)
    if not version:
        raise ValueError("Expected versioned base APK")
    previous, current = base.read_bytes(), target.read_bytes()
    old = dict(ranges(base, previous))
    delta = bytearray(b"AQD1")
    cursor = 0
    for name, (start, end) in sorted(ranges(target, current), key=lambda pair: pair[1]):
        if name not in old:
            continue
        left, right = old[name]
        if start < cursor or previous[left:right] != current[start:end]:
            continue
        if start > cursor:
            delta.extend(pack(">i", start - cursor))
            delta.extend(current[cursor:start])
        delta.extend(pack(">iI", start - end, left))
        cursor = end
    if cursor < len(current):
        delta.extend(pack(">i", len(current) - cursor))
        delta.extend(current[cursor:])
    if len(delta) < len(current):
        path = output / ("from-" + version[1] + ".aqd")
        path.write_bytes(delta)
        print(path.name, len(delta), "of", len(current))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", type=Path)
    parser.add_argument("bases", type=Path, nargs="+")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=False)
    for base in args.bases:
        build(base, args.target, args.out)
