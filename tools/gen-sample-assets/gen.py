#!/usr/bin/env python3
"""Generate the original bitmap and font assets used by the Velum examples."""

import hashlib
import json
import math
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GLASS = ROOT / "themes" / "velum.base.glass"
SAKURA = ROOT / "themes" / "velum.sub.sakura"
CLEAR = (0, 0, 0, 0)
BLACK = (0, 0, 0, 255)


def save(theme, name, content):
    assert len(content) <= 50_000, (name, len(content))
    path = theme / "assets" / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(content)


def png(width, height, paint):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    pixels = b"".join(
        b"\x00" + bytes(channel for x in range(width) for channel in paint(x, y))
        for y in range(height)
    )
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(pixels, 9))
        + chunk(b"IEND", b"")
    )


def rounded(color, width=48, height=32, radius=9, nine_patch=False):
    def paint(x, y):
        if nine_patch and (x in (0, width - 1) or y in (0, height - 1)):
            if (y in (0, height - 1) and 12 <= x < width - 12) or (
                x in (0, width - 1) and 9 <= y < height - 9
            ):
                return BLACK
            return CLEAR
        dx = max(radius - x, x - (width - 1 - radius), 0)
        dy = max(radius - y, y - (height - 1 - radius), 0)
        if dx * dx + dy * dy > radius * radius:
            return CLEAR
        return color

    return png(width, height, paint)


def backdrop(w, h, dark=False, rosy=False):
    palette = (
        ((53, 29, 65), (136, 75, 116), (73, 87, 148)) if dark and rosy else
        ((255, 194, 216), (255, 228, 235), (197, 199, 254)) if rosy else
        ((16, 27, 58), (39, 66, 104), (68, 48, 103)) if dark else
        ((177, 220, 250), (223, 249, 248), (211, 203, 252))
    )

    def paint(x, y):
        u, v = x / w, y / h
        horizon = v + 0.12 * math.sin(u * 8)
        band = min(23, max(0, int(24 * horizon))) / 23
        accent = min(15, int(u * 16)) / 15
        rgb = tuple(int((a * (1 - band) + b * band) * (1 - accent) + c * accent)
                    for a, b, c in zip(*palette))
        ring = 0.275 < math.hypot(u - 0.71, (v - 0.39) * 0.53) < 0.288
        return (*((min(255, c + 13) for c in rgb) if ring else rgb), 255)

    return png(w, h, paint)


def petal(color, angle=0.0):
    def paint(x, y):
        u, v = (x - 15.5) / 13, (y - 15.5) / 13
        s, t = u * math.cos(angle) - v * math.sin(angle), u * math.sin(angle) + v * math.cos(angle)
        if s * s / 0.55 + (t + 0.12) ** 2 > 1 or (t < -0.42 and abs(s) < (-t - 0.42) * 0.43):
            return CLEAR
        shine = 24 if s < -0.17 else 0
        return (*(min(255, c + shine) for c in color), 224)

    return png(32, 32, paint)


def ribbon(dark=False, rosy=False):
    ink = (253, 149, 191) if rosy else (160, 206, 255) if dark else (81, 133, 218)

    def paint(x, y):
        d = abs(y - 31 - 12 * math.sin(x / 34))
        wave = abs(y - 38 - 15 * math.sin(x / 38 + 1))
        if d < 2 or wave < 1.5:
            return (*ink, 210)
        if d < 13 and 12 < x < 244:
            return (*ink, 38)
        cx = (x - 181) * 0.9
        cy = y - 28
        rr = math.hypot(cx, cy)
        if 13 < rr < 15 or (rr < 8 and rosy):
            return (*ink, 185)
        return CLEAR

    return png(256, 64, paint)


def icon(key, dark=False):
    seed = hashlib.sha256(key.encode()).digest()
    color = (204, 231, 255, 255) if dark else (45, 74, 129, 255)
    accent = (255, 161, 194, 255) if dark else (130, 82, 167, 255)
    glyph = key.split(".")[-1].lower()
    variant = seed[0] % 4

    def paint(x, y):
        u, v = x - 15.5, y - 15.5
        radius = math.hypot(u, v)
        if glyph in {"back", "backunread", "left", "right", "arrow"}:
            direction = -1 if glyph in {"right", "arrow"} else 1
            return color if abs(direction * u + 6 - abs(v)) < 1.8 and abs(v) < 9 or abs(v) < 1.3 and abs(u) < 9 else CLEAR
        if glyph == "search":
            return color if 5 < math.hypot(u + 3, v + 3) < 8 or (u >= 3 and v >= 3 and abs(u - v) < 1.5 and u < 10) else CLEAR
        if glyph in {"logo", "send"}:
            return color if abs(v - 8 + abs(u) * 1.7) < 2.2 and abs(u) < 10 else CLEAR
        if glyph in {"avatarframe", "badge", "unreaddot"}:
            return accent if (10 < radius < 13 if glyph == "avatarframe" else radius < 6) else CLEAR
        shape = (radius, abs(u) + abs(v), max(abs(u), abs(v)), math.hypot(u * 0.8, v * 1.3))[variant]
        if 8 < shape < 11:
            return color
        if abs(u * (1 if seed[1] % 2 else -1) - v) < 1.5 and radius < 6:
            return accent
        return CLEAR

    return png(32, 32, paint)


# Original geometric display faces. Each letter is assigned its own combination of strokes on a 5×7 grid.
STROKES = {
    "a": [(x, 6) for x in range(1, 4)], "b": [(4, y) for y in (4, 5)],
    "c": [(4, y) for y in (1, 2)], "d": [(x, 0) for x in range(1, 4)],
    "e": [(0, y) for y in (1, 2)], "f": [(0, y) for y in (4, 5)],
    "g": [(x, 3) for x in range(1, 4)], "h": [(1, 5), (2, 4)], "i": [(3, 5), (2, 4)],
    "j": [(1, 1), (2, 2)], "k": [(3, 1), (2, 2)], "l": [(2, y) for y in (1, 2, 4, 5)],
    "m": [(0, 3)], "n": [(4, 3)], "o": [(2, 6), (2, 0)], "p": [(2, 1)],
}
LETTERS = dict(zip(
    "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ",
    (
        "abcdefmn", "bcn", "abged", "abgcdn", "fbgcn", "afgcd", "afgcedm", "abcn", "abcdefgmn", "abcdfgn",
        "abcefgmn", "afgcedmbn", "afedm", "afedbcmn", "afgdem", "afgem", "afedmcgn",
        "fegbcmn", "aold", "bcden", "femij", "femd", "febchimn", "febchknm", "abcdefmn",
        "abfgemn", "abcdefmnpk", "abfgemnk", "afgcdn", "al", "febcdmn", "fbjk",
        "fbcemnjk", "hijk", "hil", "aijd",
    ),
))
PUNCTUATION = {
    ".": [(2, 0)], ",": [(2, 1), (1, 0)], ":": [(2, 4), (2, 1)], "-": STROKES["g"],
    "_": STROKES["d"], "+": STROKES["g"] + [(2, 2), (2, 4)], "!": [(2, y) for y in (0, 2, 3, 4, 5, 6)],
    "?": STROKES["a"] + STROKES["b"] + [(2, 3), (2, 2), (2, 0)],
}


def font(name, weight):
    def glyph(cells):
        if not cells:
            return b""
        corners = [(0, 0), (0, weight), (weight, weight), (weight, 0)]
        points = [(50 + x * 92 + dx, y * 98 + dy) for x, y in sorted(cells) for dx, dy in corners]
        xs, ys = zip(*points)
        header = struct.pack(">hhhhh", len(cells), min(xs), min(ys), max(xs), max(ys))
        ends = b"".join(struct.pack(">H", end) for end in range(3, len(points), 4))
        coords = b"".join(struct.pack(">h", b - a) for axis in (xs, ys) for a, b in zip((0,) + axis, axis))
        data = header + ends + b"\0\0" + b"\1" * len(points) + coords
        return data + b"\0" * (len(data) % 2)

    missing = {(x, y) for x in range(5) for y in range(7) if x in (0, 4) or y in (0, 6)}
    glyphs = [glyph(missing)]
    for code in range(32, 127):
        char = chr(code)
        strokes = LETTERS.get(char.upper(), "")
        cells = {cell for stroke in strokes for cell in STROKES.get(stroke, [])}
        glyphs.append(glyph(cells or PUNCTUATION.get(char, [])))
    offsets = [0]
    for item in glyphs:
        offsets.append(offsets[-1] + len(item))

    count = len(glyphs)
    codes = struct.pack(">14H", 4, 32, 0, 4, 4, 1, 0, 126, 0xFFFF, 0, 32, 0xFFFF, 0xFFE1, 1) + b"\0" * 4
    strings = {1: name, 2: "Regular", 4: name + " Regular", 6: name.replace(" ", "") + "-Regular"}
    names = bytearray()
    records = []
    for code, string in strings.items():
        encoded = string.encode("utf-16be")
        records.append(struct.pack(">6H", 3, 1, 0x409, code, len(encoded), len(names)))
        names.extend(encoded)

    tables = {
        "OS/2": (
            struct.pack(">HhHHH11h", 0, 550, 400, 5, 0, *((0,) * 11)) + b"\0" * 10
            + struct.pack(">IIII", 1, 0, 0, 0) + b"VLM "
            + struct.pack(">HHHhhhHH", 64, 32, 126, 820, -180, 0, 820, 180)
        ),
        "cmap": struct.pack(">HHHHI", 0, 1, 3, 1, 12) + codes,
        "glyf": b"".join(glyphs),
        "head": struct.pack(">IIIIHHQQhhhhHHhhh", 0x10000, 0x10000, 0, 0x5F0F3CF5, 3, 1000,
                            0, 0, 0, 0, 520, 700, 0, 8, 2, 0, 0),
        "hhea": struct.pack(">IhhhH11hH", 0x10000, 820, -180, 0, 550, 0, 30, 520, 1, 0, 0,
                            0, 0, 0, 0, 0, count),
        "hmtx": struct.pack(">Hh", 550, 50) * count,
        "loca": b"".join(struct.pack(">H", offset // 2) for offset in offsets),
        "maxp": struct.pack(">IH13H", 0x10000, count, 140, 35, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0),
        "name": struct.pack(">3H", 0, len(records), 6 + 12 * len(records)) + b"".join(records) + names,
        "post": struct.pack(">IIhhIIIII", 0x30000, 0, -100, 40, 0, 0, 0, 0, 0),
    }

    def checksum(data):
        padded = data + b"\0" * (-len(data) % 4)
        return sum(value[0] for value in struct.iter_unpack(">I", padded)) & 0xFFFFFFFF

    length = len(tables)
    power = length.bit_length() - 1
    header = struct.pack(">IHHHH", 0x10000, length, 16 << power, power, length * 16 - (16 << power))
    directory, contents, offsets = bytearray(), bytearray(), {}
    start = len(header) + length * 16
    for tag, data in sorted(tables.items()):
        offset = start + len(contents)
        offsets[tag] = offset
        directory += struct.pack(">4sIII", tag.encode(), checksum(data), offset, len(data))
        contents += data + b"\0" * (-len(data) % 4)
    result = bytearray(header + directory + contents)
    struct.pack_into(">I", result, offsets["head"] + 8, (0xB1B0AFBA - checksum(result)) & 0xFFFFFFFF)
    return result


def generate():
    save(GLASS, "fonts/body.ttf", font("Velum Air", 48))
    save(GLASS, "fonts/title.ttf", font("Velum Prism", 70))
    icons = json.loads((GLASS / "theme.json").read_text(encoding="utf-8"))["icons"]
    for key in icons:
        if key == "dark":
            continue
        for dark in (False, True):
            mode = "dark" if dark else "light"
            save(GLASS, f"icons/{mode}/{key}.png", icon(key, dark))
    for mode in ("light", "dark"):
        dark = mode == "dark"
        for tier, (w, h) in {"hd": (160, 104), "fhd": (240, 156), "qhd": (320, 208)}.items():
            save(GLASS, f"bg/{mode}-{tier}.png", backdrop(w, h, dark))
        save(GLASS, f"deco/{mode}.png", ribbon(dark))
        for slot, colors in {
            "self": ((111, 123, 212, 255), (72, 81, 162, 255)),
            "peer": ((242, 248, 255, 242), (41, 53, 78, 250)),
            "card": ((241, 248, 255, 210), (38, 52, 81, 225)),
            "action": ((174, 218, 246, 255), (55, 81, 123, 255)),
        }.items():
            save(GLASS, f"panels/{mode}-{slot}.9.png", rounded(colors[dark], nine_patch=True))
    save(GLASS, "fx/prism.png", petal((135, 200, 251), math.pi / 4))

    for side in ("self", "peer"):
        for state in ("normal", "pressed"):
            color = {
                ("self", "normal"): (205, 86, 138, 255), ("self", "pressed"): (168, 48, 103, 255),
                ("peer", "normal"): (255, 233, 241, 255), ("peer", "pressed"): (252, 188, 212, 255),
            }[(side, state)]
            save(SAKURA, f"bubbles/{side}-{state}.9.png", rounded(color, nine_patch=True))
    save(SAKURA, "bg/bloom.png", backdrop(240, 156, rosy=True))
    save(SAKURA, "fx/petal.png", petal((238, 125, 175), angle=0.38))
    save(SAKURA, "deco/branch.png", ribbon(rosy=True))


if __name__ == "__main__":
    generate()
