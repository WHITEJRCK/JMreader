#!/usr/bin/env python3
"""Surgically remove MethodParameters attributes from .class files.

javac 21 emits `MethodParameters` with `<no name>` entries for synthetic
lambda parameters; some r8 releases NPE on those (DexString.<init> receives
null). The attribute is debug-only data, so dropping it is safe.

Everything except the deleted attribute bytes (and the enclosing member's
attribute count) is left byte-identical, so the class stays valid.
"""
import struct
import sys
from pathlib import Path

MAGIC = b"\xca\xfe\xba\xbe"


def strip(path: Path) -> bool:
    d = path.read_bytes()
    if d[:4] != MAGIC:
        return False

    i = 8
    cp_count = struct.unpack(">H", d[i:i + 2])[0]
    i += 2
    utf8 = {}
    j = 1
    while j < cp_count:
        tag = d[i]
        i += 1
        if tag == 1:
            ln = struct.unpack(">H", d[i:i + 2])[0]
            utf8[j] = d[i + 2:i + 2 + ln]
            i += 2 + ln
        elif tag in (7, 8, 16, 19, 20):
            i += 2
        elif tag == 15:
            i += 3
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
            i += 4
        elif tag in (5, 6):
            i += 8
            j += 1
        else:
            raise ValueError(f"bad constant pool tag {tag}")
        j += 1

    i += 6                                    # access, this, super
    iface_count = struct.unpack(">H", d[i:i + 2])[0]
    i += 2 + iface_count * 2

    # (offset_of_attr_count, new_count, [(start, end) removal spans])
    fixes = []

    for _ in range(2):                        # fields, then methods
        member_count = struct.unpack(">H", d[i:i + 2])[0]
        i += 2
        for _ in range(member_count):
            i += 6                            # access, name, desc
            attr_count_pos = i
            attr_count = struct.unpack(">H", d[i:i + 2])[0]
            i += 2
            spans = []
            for _ in range(attr_count):
                start = i
                name_index = struct.unpack(">H", d[i:i + 2])[0]
                length = struct.unpack(">I", d[i + 2:i + 6])[0]
                i += 6 + length
                if utf8.get(name_index) == b"MethodParameters":
                    spans.append((start, i))
            if spans:
                fixes.append((attr_count_pos, attr_count - len(spans), spans))

    if not fixes:
        return False

    out = bytearray(d)
    # Process members from the end of the file towards the front, so deleting a
    # span never shifts an offset we still have to touch.
    for pos, new_count, spans in sorted(fixes, key=lambda f: f[0], reverse=True):
        for start, end in sorted(spans, reverse=True):
            del out[start:end]
        struct.pack_into(">H", out, pos, new_count)

    path.write_bytes(bytes(out))
    return True


def main(argv):
    total = 0
    for arg in argv:
        for f in Path(arg).rglob("*.class"):
            if strip(f):
                total += 1
    print(f"stripped MethodParameters from {total} class files")


if __name__ == "__main__":
    main(sys.argv[1:])
