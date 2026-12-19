#!/usr/bin/env python3
"""Fail CI when re-recorded screenshots differ from the committed ones.

A library update can change how a PNG is encoded without changing a single
pixel. Such a file is put back to its committed bytes and passes; a file whose
pixels differ, or one that was added or deleted, fails the check.

Usage: screenshot_drift.py [--restore-only] PATH... (directories or files under git)

--restore-only puts encoding-only files back and always passes, for a job that
commits the remaining changes back to the pull request instead of failing.
Standard library only, so it runs on a bare CI runner.
"""

import struct
import subprocess
import sys
import zlib

PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
CHANNELS = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}


class UnsupportedPng(Exception):
    """A PNG this decoder can't read; the caller treats it as changed."""


def _unfilter(raw, width, height, bpp, stride):
    """Undo PNG scanline filters, returning the raw sample bytes."""
    if len(raw) < height * (stride + 1):
        raise UnsupportedPng(f"image data too short: {len(raw)} bytes for {height} rows of {stride}")
    out = bytearray()
    prev = bytearray(stride)
    pos = 0
    for _ in range(height):
        kind = raw[pos]
        line = bytearray(raw[pos + 1 : pos + 1 + stride])
        pos += 1 + stride
        for i in range(stride):
            left = line[i - bpp] if i >= bpp else 0
            up = prev[i]
            if kind == 1:
                line[i] = (line[i] + left) & 0xFF
            elif kind == 2:
                line[i] = (line[i] + up) & 0xFF
            elif kind == 3:
                line[i] = (line[i] + ((left + up) >> 1)) & 0xFF
            elif kind == 4:
                ul = prev[i - bpp] if i >= bpp else 0
                p = left + up - ul
                pa, pb, pc = abs(p - left), abs(p - up), abs(p - ul)
                pred = left if pa <= pb and pa <= pc else up if pb <= pc else ul
                line[i] = (line[i] + pred) & 0xFF
            elif kind != 0:
                raise UnsupportedPng(f"filter type {kind}")
        out += line
        prev = line
    return out


def decode_rgba(data):
    """Return (width, height, RGBA bytes at 16 bits a channel) for a PNG."""
    if not data.startswith(PNG_SIGNATURE):
        raise UnsupportedPng("not a PNG")
    pos = len(PNG_SIGNATURE)
    idat = bytearray()
    palette = trns = header = None
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos : pos + 4])
        kind = data[pos + 4 : pos + 8]
        body = data[pos + 8 : pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            header = struct.unpack(">IIBBBBB", body)
        elif kind == b"PLTE":
            palette = body
        elif kind == b"tRNS":
            trns = body
        elif kind == b"IDAT":
            idat += body
        elif kind == b"IEND":
            break
    if header is None:
        raise UnsupportedPng("no IHDR")
    width, height, depth, color, _, _, interlace = header
    if interlace or color not in CHANNELS or depth not in (1, 2, 4, 8, 16):
        raise UnsupportedPng(f"color {color}, depth {depth}, interlace {interlace}")
    channels = CHANNELS[color]
    bits = channels * depth
    stride = (width * bits + 7) // 8
    samples = _unfilter(zlib.decompress(bytes(idat)), width, height, max(1, bits // 8), stride)

    top = (1 << depth) - 1

    def sample(row, index):
        if depth == 16:
            return struct.unpack_from(">H", samples, row * stride + index * 2)[0]
        if depth == 8:
            return samples[row * stride + index]
        bit = index * depth
        byte = samples[row * stride + bit // 8]
        return (byte >> (8 - depth - bit % 8)) & top

    def scale(value):
        return value * 65535 // top

    out = bytearray()
    for y in range(height):
        for x in range(width):
            base = x * channels
            if color == 3:
                index = sample(y, base)
                if palette is None or index * 3 + 3 > len(palette):
                    raise UnsupportedPng("palette index out of range")
                r, g, b = (v * 257 for v in palette[index * 3 : index * 3 + 3])
                a = (trns[index] * 257) if trns is not None and index < len(trns) else 65535
            elif color in (0, 4):
                gray = sample(y, base)
                r = g = b = scale(gray)
                if color == 4:
                    a = scale(sample(y, base + 1))
                else:
                    a = 0 if trns is not None and gray == struct.unpack(">H", trns[:2])[0] else 65535
            else:
                rgb = tuple(sample(y, base + i) for i in range(3))
                r, g, b = (scale(v) for v in rgb)
                if color == 6:
                    a = scale(sample(y, base + 3))
                else:
                    a = 0 if trns is not None and rgb == struct.unpack(">HHH", trns[:6]) else 65535
            if a == 0:
                r = g = b = 0  # fully transparent: the color is invisible
            out += struct.pack(">HHHH", r, g, b, a)
    return width, height, bytes(out)


def _header_and_stream(data):
    """IHDR plus the decompressed image stream, or None for a non-PNG."""
    if not data.startswith(PNG_SIGNATURE):
        return None
    pos, header, idat = len(PNG_SIGNATURE), None, bytearray()
    while pos + 8 <= len(data):
        (length,) = struct.unpack(">I", data[pos : pos + 4])
        kind = data[pos + 4 : pos + 8]
        if kind == b"IHDR":
            header = data[pos + 8 : pos + 8 + length]
        elif kind in (b"PLTE", b"tRNS"):
            header = (header or b"") + kind + data[pos + 8 : pos + 8 + length]
        elif kind == b"IDAT":
            idat += data[pos + 8 : pos + 8 + length]
        pos += 12 + length
    return header, zlib.decompress(bytes(idat))


def same_pixels(old, new):
    """True when two PNGs decode to the same image."""
    try:
        # Fast path: most encoding-only changes are compression or metadata
        # chunks, which leave the decompressed stream identical.
        fast_old, fast_new = _header_and_stream(old), _header_and_stream(new)
        if fast_old is not None and fast_old == fast_new:
            return True
        # Same header, palette and transparency: compare the unfiltered samples,
        # which a different choice of scanline filter leaves equal.
        if fast_old is not None and fast_new is not None and fast_old[0] == fast_new[0]:
            width, height, depth, color, _, _, interlace = struct.unpack(">IIBBBBB", fast_old[0][:13])
            if not interlace and color in CHANNELS:
                bits = CHANNELS[color] * depth
                stride = (width * bits + 7) // 8
                bpp = max(1, bits // 8)
                return _unfilter(fast_old[1], width, height, bpp, stride) == _unfilter(
                    fast_new[1], width, height, bpp, stride
                )
        return decode_rgba(old) == decode_rgba(new)
    except (UnsupportedPng, zlib.error, struct.error, IndexError, ValueError) as e:
        print(f"Could not compare pixels ({e}); counting the file as changed.", file=sys.stderr)
        return False


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True).stdout


def main(args):
    restore_only = "--restore-only" in args
    paths = [a for a in args if a != "--restore-only"]
    if not paths:
        print("usage: screenshot_drift.py [--restore-only] PATH...", file=sys.stderr)
        return 2
    entries = git("status", "--porcelain", "-z", "--untracked-files=all", "--", *paths).split(b"\0")
    drift = []
    restored = 0
    for entry in filter(None, entries):
        status, path = entry[:2].decode(), entry[3:].decode()
        if status.strip() == "M" and path.endswith(".png"):
            with open(path, "rb") as f:
                new = f.read()
            if same_pixels(git("show", f"HEAD:{path}"), new):
                git("checkout", "--", path)
                restored += 1
                continue
        drift.append(f"{status} {path}")
    if restored:
        print(f"{restored} screenshot(s) changed only in encoding; kept the committed files.")
    if drift and restore_only:
        print("Screenshots whose pixels changed:")
        print("\n".join(drift))
        return 0
    if drift:
        print("\n".join(drift))
        print(
            "::error::Recorded screenshots differ from the committed ones; re-record "
            "(./gradlew test -Proborazzi.test.record=true) and commit them."
        )
        return 1
    print("Recorded screenshots match the committed ones.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
