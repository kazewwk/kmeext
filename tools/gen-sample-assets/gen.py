#!/usr/bin/env python3
"""Generate the original bitmap assets used by the Velum examples."""

import io
import json
import math
import struct
import zlib
from pathlib import Path

from PIL import Image, ImageColor

from glyphs import GLYPHS, SUPERSAMPLE, Pen, curve, icon, scaled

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


FRAME_SIZE = 384
FRAME_KEYS = {"titleBar.avatarFrame", "drawer.avatarFrame", "settings.avatarFrame"}


def avatar_frame(palette, sakura):
    pen = Pen(FRAME_SIZE)
    pen.draw.ellipse(scaled((18, 18, 366, 366)), outline=255, width=23 * SUPERSAMPLE)
    alpha = pen.mask.resize((FRAME_SIZE, FRAME_SIZE), Image.Resampling.LANCZOS)
    start = ImageColor.getrgb(palette["iconSelected"])
    end = ImageColor.getrgb(palette["badge"])
    # Project onto the gradient's diagonal. Its endpoints touch opposite sides of the ring.
    colors = [
        tuple(round(a + (b - a) * min(1, max(0, (value - 144) / 480))) for a, b in zip(start, end))
        for value in range(2 * FRAME_SIZE - 1)
    ]
    image = Image.new("RGB", alpha.size)
    image.putdata([colors[x + y] for y in range(FRAME_SIZE) for x in range(FRAME_SIZE)])
    image.putalpha(alpha)
    if sakura:
        petals = Pen(FRAME_SIZE)
        petals.polygon(
            *curve((280, 62), (281, 50), (285, 40), (294, 40)),
            (296, 46),
            *curve((301, 42), (310, 45), (311, 61), (280, 62)),
        )
        petals.polygon(
            *curve((315, 82), (317, 70), (319, 65), (326, 63)),
            (329, 69),
            *curve((335, 68), (341, 76), (332, 82), (315, 82)),
        )
        layer = Image.new("RGBA", alpha.size, palette["primary"])
        layer.putalpha(petals.mask.resize(alpha.size, Image.Resampling.LANCZOS))
        image.alpha_composite(layer)
    return image


def palette_for(base, leaf, mode):
    return base["tokens"]["color"] | leaf["tokens"]["color"] | (
        base["tokens"]["dark"]["color"] | leaf["tokens"]["dark"]["color"] if mode == "dark" else {}
    )


def generate_icons(theme, base, leaf):
    for mode in ("light", "dark"):
        palette = palette_for(base, leaf, mode)
        icons = leaf["icons"]["dark"] if mode == "dark" else {
            key: entry for key, entry in leaf["icons"].items() if key != "dark"
        }
        assert icons.keys() == GLYPHS.keys() | FRAME_KEYS
        for key, entry in icons.items():
            if key in FRAME_KEYS:
                continue
            for state, path in (entry.items() if isinstance(entry, dict) else [("normal", entry)]):
                color = "icon"
                if state == "selected" or key in {"drawer.checkedIn", "titleBar.logo"}:
                    color = "iconSelected"
                elif key == "list.unreadDot":
                    color = "badge"
                elif key == "chatStatus.online":
                    color = "primary"
                elif state == "disabled":
                    color = "textSecondary"
                save_png(theme, path, icon(key, palette[color]))
        save_png(theme, icons["titleBar.avatarFrame"], avatar_frame(palette, theme == SAKURA))


def save_png(theme, path, image):
    data = io.BytesIO()
    image.save(data, format="PNG", optimize=True)
    save(theme, path.removeprefix("assets/"), data.getvalue())


def generate():
    base = json.loads((GLASS / "theme.json").read_text(encoding="utf-8"))
    leaf = json.loads((SAKURA / "theme.json").read_text(encoding="utf-8"))
    generate_icons(GLASS, base, base)
    generate_icons(SAKURA, base, leaf)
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
