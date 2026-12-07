#!/usr/bin/env python3
"""Generate the original bitmap assets used by the Kmeext examples."""

import io
import json
import math
import struct
import zlib
from pathlib import Path

from PIL import Image, ImageColor

from glyphs import GLYPHS, SUPERSAMPLE, Pen, curve, icon, scaled

ROOT = Path(__file__).resolve().parents[2]
GLASS = ROOT / "themes" / "kmeext.base.glass"
SAKURA = ROOT / "themes" / "kmeext.sub.sakura"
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


def backdrop(w, h, dark=False):
    palette = (
        ((16, 27, 58), (39, 66, 104), (68, 48, 103)) if dark else
        ((177, 220, 250), (223, 249, 248), (211, 203, 252))
    )

    def ease(t):
        t = min(1.0, max(0.0, t))
        return t * t * (3 - 2 * t)

    def paint(x, y):
        # Continuous bands (the old 24- and 16-step quantisation turned into visible stairs once the
        # small source was stretched across a phone screen) and an anti-aliased ring.
        u, v = (x + 0.5) / w, (y + 0.5) / h
        band = ease(v + 0.12 * math.sin(u * 8))
        accent = ease(u) * 0.92
        rgb = [(a * (1 - band) + b * band) * (1 - accent) + c * accent for a, b, c in zip(*palette)]
        distance = abs(math.hypot(u - 0.71, (v - 0.39) * 0.53) - 0.2815)
        ring = max(0.0, 1 - distance / (0.0065 + 1.2 / w))
        return (*(min(255, round(c + 13 * ring)) for c in rgb), 255)

    return png(w, h, paint)


def bloom(w, h):
    center = ((w - 1) / 2, (h - 1) / 2)
    radii = (w * 0.46, h * 0.46)
    inner = (230, 148, 216)
    outer = (181, 155, 252)

    def paint(x, y):
        radius = math.hypot((x - center[0]) / radii[0], (y - center[1]) / radii[1])
        if radius >= 1:
            return CLEAR
        alpha = round(176 * (1 - radius * radius) ** 2)
        rgb = tuple(round(a + (b - a) * radius) for a, b in zip(inner, outer))
        return (*rgb, alpha)

    return png(w, h, paint)


def petal(color, angle=0.0, *, size=32, alpha=224, samples=1, feather=0.0):
    """Petal sprite. `samples` supersamples each pixel (samples x samples) and `feather` softens the outline,
    both for the full-screen wallpaper variants, which are scaled up far enough to show stair-stepped edges."""
    cos, sin = math.cos(angle), math.sin(angle)

    def shape(px, py):
        u = (px * 32 / size - 16) / 13
        v = (py * 32 / size - 16) / 13
        s, t = u * cos - v * sin, u * sin + v * cos
        field = s * s / 0.55 + (t + 0.12) ** 2
        if field > 1 or (t < -0.42 and abs(s) < (-t - 0.42) * 0.43):
            return 0.0, s
        if feather > 0 and field > 1 - feather:
            edge = (1 - field) / feather
            return edge * edge * (3 - 2 * edge), s
        return 1.0, s

    def paint(x, y):
        coverage, shine = 0.0, 0.0
        for i in range(samples):
            for j in range(samples):
                c, s = shape(x + (i + 0.5) / samples, y + (j + 0.5) / samples)
                coverage += c
                if feather > 0:
                    # Wallpaper variants: a soft sheen instead of the sprite's hard two-tone split.
                    k = min(1.0, max(0.0, (-0.02 - s) / 0.34))
                    shine += c * 24 * k * k * (3 - 2 * k)
                else:
                    shine += c * (24 if s < -0.17 else 0)
        coverage /= samples * samples
        if coverage <= 0:
            return CLEAR
        lift = shine / (coverage * samples * samples)
        return (*(min(255, round(c + lift)) for c in color), round(alpha * coverage))

    return png(size, size, paint)


def save_wallpaper_prisms():
    # The live wallpaper scales its prism to fill the screen, so it gets its own large, anti-aliased,
    # softly feathered variants; the 32 px sprite stays for particles and touch bursts.
    save(GLASS, "fx/prism-wallpaper-light.png",
         petal((135, 200, 251), math.pi / 4, size=384, alpha=150, samples=3, feather=0.14))
    save(GLASS, "fx/prism-wallpaper-dark.png",
         petal((87, 74, 135), math.pi / 4, size=384, alpha=92, samples=3, feather=0.14))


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
            *curve((288, 68), (275, 58), (269, 40), (277, 25)),
            (283, 31),
            *curve((288, 26), (308, 41), (301, 54), (288, 68)),
        )
        petals.polygon(
            *curve((310, 77), (321, 62), (337, 53), (354, 61)),
            (349, 68),
            *curve((354, 74), (336, 88), (321, 86), (310, 77)),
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
    save_wallpaper_prisms()

    for side in ("self", "peer"):
        for state in ("normal", "pressed"):
            color = {
                ("self", "normal"): (205, 86, 138, 255), ("self", "pressed"): (168, 48, 103, 255),
                ("peer", "normal"): (255, 233, 241, 255), ("peer", "pressed"): (252, 188, 212, 255),
            }[(side, state)]
            save(SAKURA, f"bubbles/{side}-{state}.9.png", rounded(color, nine_patch=True))
    save(SAKURA, "bg/bloom.png", bloom(240, 156))
    save(SAKURA, "fx/petal.png", petal((238, 125, 175), angle=0.38))
    save(SAKURA, "deco/branch.png", ribbon(rosy=True))


if __name__ == "__main__":
    generate()
