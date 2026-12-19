#!/usr/bin/env python3
# Copyright (C) 2026 Hyprism Launcher
# SPDX-License-Identifier: GPL-3.0-only
"""Makes a copy of HytaleServer.jar that loads its native libraries on Android arm64.

ZstdNative and QuicheNative extract native/linux-arm64/*.so from the jar. This
replaces those two glibc builds with Android ones. Servers before 0.8.2 accept
Linux only on amd64 and extract native/linux-x64/*.so: there those entries are
replaced and the "amd64" constant of the two classes becomes "aarch64".
RocksDbNative needs no patch: it honours -Drocksdb.lib.path.
The server calls Netty's Quic.ensureAvailability(), whose native library exists
only for glibc; with the QUICHE transport Netty QUIC is not used, so that method
returns at once.

    patch-server-jar.py <in.jar> <out.jar> <libzstd.so> <libquiche.so>
"""
import struct
import sys
import zipfile

PATCHED_CLASSES = {
    "com/hypixel/hytale/protocol/io/ZstdNative.class",
    "com/hypixel/hytale/lib/quiche/QuicheNative.class",
}


def rewrite_utf8(data: bytes, old: str, new: str) -> bytes:
    """Rewrites CONSTANT_Utf8 entries equal to `old` in a class file."""
    out = bytearray(data[:10])
    count = struct.unpack(">H", data[8:10])[0]
    pos, index, hits = 10, 1, 0
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4,
             15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while index < count:
        tag = data[pos]
        if tag == 1:
            length = struct.unpack(">H", data[pos + 1:pos + 3])[0]
            text = data[pos + 3:pos + 3 + length]
            if text == old.encode():
                text = new.encode()
                hits += 1
            out += bytes([1]) + struct.pack(">H", len(text)) + text
            pos += 3 + length
        else:
            size = sizes[tag]
            out += data[pos:pos + 1 + size]
            pos += 1 + size
        index += 2 if tag in (5, 6) else 1
    if hits == 0:
        raise SystemExit(f"constant {old!r} not found")
    return bytes(out + data[pos:])


def rewrite_long(data: bytes, old: int, new: int) -> bytes:
    """Rewrites the one CONSTANT_Long equal to `old` in a class file."""
    count = struct.unpack(">H", data[8:10])[0]
    pos, index, hits, out = 10, 1, 0, bytearray(data)
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4,
             15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while index < count:
        tag = data[pos]
        if tag == 1:
            pos += 3 + struct.unpack(">H", data[pos + 1:pos + 3])[0]
        else:
            if tag == 5 and struct.unpack(">q", data[pos + 1:pos + 9])[0] == old:
                out[pos + 1:pos + 9] = struct.pack(">q", new)
                hits += 1
            pos += 1 + sizes[tag]
        index += 2 if tag in (5, 6) else 1
    if hits != 1:
        raise SystemExit(f"long constant {old} found {hits} times")
    return bytes(out)


# Every ECS system keeps a HistoricMetric sampled every 33 333 333 ns (30 a second) over windows of
# 1 s, 1 min and 5 min: 9 000 samples in two long[] each, ~34 MB of heap, read only by /world perf.
# One sample a second keeps the same windows with 300 samples.
STORE_CLASS = "com/hypixel/hytale/component/Store.class"

# Netty's Quic, whichever package its version puts it in.
QUIC_CLASS_SUFFIX = "/codec/quic/Quic.class"


def empty_void_method(data: bytes, name: str) -> bytes:
    """Makes the method `void name()` return at once. Its code keeps its length
    (NOPs, then return), so stack map frames and line numbers stay valid."""
    def u16(at: int) -> int:
        return struct.unpack(">H", data[at:at + 2])[0]

    def u32(at: int) -> int:
        return struct.unpack(">I", data[at:at + 4])[0]

    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4,
             15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    utf8, pos, index = {}, 10, 1
    while index < u16(8):
        tag = data[pos]
        if tag == 1:
            length = u16(pos + 1)
            utf8[index] = data[pos + 3:pos + 3 + length]
            pos += 3 + length
        else:
            pos += 1 + sizes[tag]
        index += 2 if tag in (5, 6) else 1
    pos += 6  # access flags, this class, super class
    pos += 2 + 2 * u16(pos)  # interfaces
    for table in ("fields", "methods"):
        members = u16(pos)
        pos += 2
        for _ in range(members):
            wanted = (table == "methods" and utf8[u16(pos + 2)] == name.encode()
                      and utf8[u16(pos + 4)] == b"()V")
            attributes = u16(pos + 6)
            pos += 8
            for _ in range(attributes):
                if wanted and utf8[u16(pos)] == b"Code":
                    # name u2, length u4, max_stack u2, max_locals u2, code_length u4, code
                    start, length = pos + 14, u32(pos + 10)
                    return data[:start] + bytes(length - 1) + b"\xb1" + data[start + length:]
                pos += 6 + u32(pos + 2)
    raise SystemExit(f"method {name} not found")


def main() -> None:
    src, dst, zstd, quiche = sys.argv[1:5]
    done = set()
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        arm64 = "native/linux-arm64/libquiche.so" in zin.namelist()
        classes = set() if arm64 else PATCHED_CLASSES
        folder = "native/linux-arm64/" if arm64 else "native/linux-x64/"
        replacements = {
            folder + "libzstd.so": open(zstd, "rb").read(),
            folder + "libquiche.so": open(quiche, "rb").read(),
        }
        for item in zin.infolist():
            data = zin.read(item.filename)
            if item.filename in classes:
                data = rewrite_utf8(data, "amd64", "aarch64")
                done.add(item.filename)
            elif item.filename.endswith(QUIC_CLASS_SUFFIX):
                data = empty_void_method(data, "ensureAvailability")
            elif item.filename == STORE_CLASS:
                data = rewrite_long(data, 33333333, 1000000000)
                done.add(item.filename)
            elif item.filename in replacements:
                data = replacements[item.filename]
                done.add(item.filename)
            zout.writestr(item, data)
    missing = (classes | set(replacements) | {STORE_CLASS}) - done
    if missing:
        raise SystemExit(f"entries not found: {sorted(missing)}")
    print(f"wrote {dst}")


if __name__ == "__main__":
    main()
