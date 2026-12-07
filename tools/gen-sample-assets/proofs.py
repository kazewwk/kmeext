#!/usr/bin/env python3
"""Render review sheets and measure contrast against the bundled theme surfaces."""

import json
import math
from bisect import bisect_left
from functools import lru_cache
from statistics import median_low
from subprocess import check_output

from PIL import Image, ImageDraw, ImageFont

from gen import FRAME_KEYS, GLASS, ROOT, SAKURA, palette_for

OUTPUT = ROOT / ".collab" / "shots" / "assets"
MODES = ("light", "dark")
THEMES = (GLASS, SAKURA)
TILE = 160
COLUMNS = 8
GUTTER = 4
MARGIN = 24
SECTIONS = (
    "titleBar", "tab", "popup", "list", "chatStatus", "chatTips",
    "input", "panel", "drawer", "contacts", "settings", "secondary", "dialog",
)


def argb(value):
    digits = bytes.fromhex(value.removeprefix("#"))
    return (*digits, 255) if len(digits) == 3 else (*digits[1:], digits[0])


def over(front, back):
    alpha = front[3] / 255
    return tuple(round(f * alpha + b * (1 - alpha)) for f, b in zip(front[:3], back))


def gradient(first, last):
    return {tuple(round(a + (b - a) * step / 255) for a, b in zip(first, last)) for step in range(256)}


@lru_cache
def luminance(rgb):
    channels = (channel / 255 for channel in rgb)
    r, g, b = (c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in channels)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def lowest_contrast(image, backgrounds):
    foregrounds = {pixel[:3] for pixel in image.getdata() if pixel[3] == 255}
    order = sorted(backgrounds, key=luminance)
    levels = [luminance(rgb) for rgb in order]
    worst = (math.inf, order[0])
    for rgb in foregrounds:
        foreground = luminance(rgb)
        pos = bisect_left(levels, foreground)
        for i in (max(0, pos - 1), min(pos, len(order) - 1)):
            low, high = sorted((levels[i], foreground))
            worst = min(worst, ((high + 0.05) / (low + 0.05), order[i]))
    return worst


class Proof:
    def __init__(self, theme, mode, base, leaf):
        self.name = theme.name.split(".")[-1]
        self.mode = mode
        self.theme = theme
        self.colors = palette_for(base, leaf, mode)
        self.icons = leaf["icons"]["dark"] if mode == "dark" else {
            key: value for key, value in leaf["icons"].items() if key != "dark"
        }
        components = base["components"]
        material = base["tokens"]["material"][components["tabBar"]["background"].split("/")[-1]]
        if mode == "dark":
            material = material | base["tokens"]["dark"]["material"]["glass"]
        glass = argb(material["tint"])
        wallpaper = self.asset(f"assets/bg/{mode}-qhd.png")
        global_bg = {pixel[:3] for pixel in wallpaper.getdata()}
        page = self.color("background")[:3]
        if theme == SAKURA:
            main = gradient(page, self.color("gradientEnd")[:3])
            chat = main if mode == "dark" else {
                pixel[:3] for pixel in self.asset("assets/bg/bloom.png").getdata()
            } | {page}
        else:
            mist = self.color("mist")
            main = global_bg | {over(mist, rgb) for rgb in global_bg}
            chat = global_bg
        drawer = {over((0, 0, 0, 36), rgb) for rgb in global_bg}
        card_image = base["components"]["listItem"]["card"]["background"]
        card_pixel = self.asset((card_image["dark"] if mode == "dark" else card_image)["src"]).getpixel((24, 16))
        self.list_cards = {over(card_pixel, rgb) for rgb in main}
        card_on_page = {over(card_pixel, page)}
        main_glass = {over(glass, rgb) for rgb in main}
        chat_glass = {over(glass, rgb) for rgb in chat}
        page_glass = {over(glass, page)}
        drawer_cards = {over(card_pixel, rgb) for rgb in drawer}
        drawer_rows = drawer_cards | {
            over(self.color(color), rgb) for color in ("surface", "surfaceVariant") for rgb in drawer
        }
        frost = (base["tokens"]["dark"] if mode == "dark" else base["tokens"])["material"]["frost"]["tint"]
        self.backgrounds = {
            "titleBar": main_glass | chat_glass | page_glass,
            "tab": main_glass | page_glass,
            "popup": self.list_cards,
            "list": self.list_cards,
            "chatStatus": chat_glass,
            "chatTips": {over(card_pixel, rgb) for rgb in chat},
            "input": chat_glass,
            "panel": {over(self.color("surface"), rgb) for rgb in chat},
            "drawer": drawer_rows,
            "contacts": card_on_page,
            "settings": card_on_page,
            "secondary": page_glass | chat_glass,
            "dialog": {over(card_pixel, rgb) for rgb in main | chat | {page}},
            "titleBar.logo": main_glass | global_bg,
            "titleBar.avatarFrame": main_glass | self.list_cards,
            "drawer.avatarFrame": drawer_cards,
            "drawer.back": {over(argb(frost), rgb) for rgb in drawer} | drawer_rows,
            "settings.avatarFrame": card_on_page,
            "settings.arrow": page_glass,
        }

    def asset(self, path):
        candidate = self.theme / path
        with Image.open(candidate if candidate.exists() else GLASS / path) as image:
            return image.convert("RGBA")

    def color(self, name):
        return argb(self.colors[name])

    def background(self, key):
        return self.backgrounds.get(key, self.backgrounds[key.split(".")[0]])

    def card(self):
        return median_low(sorted(self.list_cards, key=luminance))

    @property
    def label(self):
        return ("棱镜玻璃" if self.theme == GLASS else "樱花") + (" · 浅色" if self.mode == "light" else " · 深色")


@lru_cache
def font(size, bold=False):
    weight = ":style=Bold" if bold else ":style=Regular"
    info = check_output(
        ["fc-match", "--format=%{file}\t%{index}", "Noto Sans CJK SC" + weight],
        text=True,
    )
    path, index = info.split("\t")
    return ImageFont.truetype(path, size, index=int(index))


def icon_sheet(proof):
    tiles = []
    ratios = {}
    for key, entry in proof.icons.items():
        section = key.split(".")[0]
        variants = entry if isinstance(entry, dict) else {"normal": entry}
        for state, path in variants.items():
            glyph = proof.asset(path)
            ratio, background = lowest_contrast(glyph, proof.background(key))
            previous = ratios.get(section, (math.inf, ""))
            ratios[section] = min(previous, (ratio, f"{key}/{state}"))
            tiles.append((key, state if len(variants) > 1 else "", glyph, background))
    width = 2 * MARGIN + COLUMNS * TILE + (COLUMNS - 1) * GUTTER
    height = 121 + math.ceil(len(tiles) / COLUMNS) * (TILE + GUTTER)
    sheet = Image.new("RGB", (width, height), proof.color("background")[:3])
    draw = ImageDraw.Draw(sheet)
    heading = proof.color("textPrimary")[:3]
    draw.text((MARGIN, 18), proof.label + "图标", font=font(30, True), fill=heading)
    draw.text((MARGIN, 60), f"{len(proof.icons)} 个键 · 每格左 96 px／右 48 px · 背景取该素材对比度最低的主题色",
              font=font(14), fill=heading)
    for i, (key, state, glyph, background) in enumerate(tiles):
        x = MARGIN + i % COLUMNS * (TILE + GUTTER)
        y = 96 + i // COLUMNS * (TILE + GUTTER)
        draw.rectangle((x, y, x + TILE - 1, y + TILE - 1), fill=background)
        for size, offset in ((96, 7), (48, 105)):
            rendered = glyph.resize((size, size), Image.Resampling.LANCZOS)
            sheet.paste(rendered, (x + offset, y + (112 - size) // 2), rendered)
        ink = ("#FFFFFF" if luminance(background) < 0.179 else "#15223B")
        draw.text((x + 80, y + 117), key, font=font(12, True), fill=ink, anchor="mt")
        if state:
            draw.text((x + 80, y + 135), state, font=font(11), fill=ink, anchor="mt")
    sheet.save(OUTPUT / f"{proof.name}-{proof.mode}.png", optimize=True)
    return ratios


def draw_avatar(sheet, proof, center, size, initial):
    large = 4 * size
    avatar = Image.new("RGBA", (large, large))
    draw = ImageDraw.Draw(avatar)
    pad = round(large * 0.066)
    drawn_color = proof.color("textSecondary")[:3]
    draw.ellipse((pad, pad, large - pad, large - pad), fill=drawn_color)
    ink = "#FFFFFF" if luminance(drawn_color) < 0.179 else "#182642"
    draw.text((large / 2, large / 2 - size * 0.08), initial, font=font(round(large * 0.35), True),
              fill=ink, anchor="mm")
    avatar = avatar.resize((size, size), Image.Resampling.LANCZOS)
    frame = proof.asset(proof.icons["titleBar.avatarFrame"])
    assert frame.width == frame.height == 384
    avatar.alpha_composite(frame.resize((size, size), Image.Resampling.LANCZOS))
    sheet.paste(avatar, (center[0] - size // 2, center[1] - size // 2), avatar)


def avatar_sheet(proofs):
    sheet = Image.new("RGB", (1080, 648), "#E6EBF4")
    draw = ImageDraw.Draw(sheet)
    draw.text((28, 16), "头像框", font=font(31, True), fill="#20304D")
    for i, proof in enumerate(proofs):
        x, y = 28 + i % 2 * 520, 78 + i // 2 * 278
        draw.rounded_rectangle((x, y, x + 504, y + 262), radius=14, fill=proof.card())
        ink = proof.color("textPrimary")[:3]
        draw.text((x + 20, y + 12), proof.label, font=font(18, True), fill=ink)
        for offset, size in ((155, 150), (364, 48)):
            draw_avatar(sheet, proof, (x + offset, y + 136), size, proof.name[0].upper())
            draw.text((x + offset, y + 225), f"{size} px", font=font(15), fill=ink, anchor="mt")
    sheet.save(OUTPUT / "avatarframe.png", optimize=True)


def font_sheet(proofs, base):
    sheet = Image.new("RGB", (1080, 574), "#E6EBF4")
    draw = ImageDraw.Draw(sheet)
    draw.text((28, 16), "会话文字", font=font(31, True), fill="#20304D")
    hint = base["components"]["inputField"]["hintText"]
    for i, proof in enumerate(proofs):
        x, y = 28 + i % 2 * 520, 78 + i // 2 * 243
        draw.rounded_rectangle((x, y, x + 504, y + 227), radius=14, fill=proof.card())
        primary = proof.color("textPrimary")[:3]
        secondary = proof.color("textSecondary")[:3]
        draw.text((x + 20, y + 12), proof.label, font=font(16), fill=secondary)
        draw.text((x + 20, y + 45), "素材联调", font=font(24, True), fill=primary)
        draw.text((x + 484, y + 45), "09:42", font=font(20), fill=secondary, anchor="rt")
        draw.text((x + 20, y + 86), "版本 2.6 已上传，Build 128 通过。", font=font(22), fill=secondary)
        field = over(proof.color("surface"), proof.card())
        draw.rounded_rectangle((x + 20, y + 148, x + 484, y + 200), radius=17, fill=field)
        draw.text((x + 35, y + 174), hint["zh"] + "  ·  " + hint["en"], font=font(19), fill=secondary, anchor="lm")
    sheet.save(OUTPUT / "fonts.png", optimize=True)


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    base, leaf = (json.loads((theme / "theme.json").read_text(encoding="utf-8")) for theme in THEMES)
    assert "font" not in base["tokens"] and "font" not in leaf["tokens"]
    proofs = [Proof(theme, mode, base, data) for theme, data in zip(THEMES, (base, leaf)) for mode in MODES]
    measurements = [icon_sheet(proof) for proof in proofs]
    avatar_sheet(proofs)
    font_sheet(proofs, base)
    print("| 栏位 | 玻璃浅 | 玻璃深 | 樱花浅 | 樱花深 |")
    print("| --- | ---: | ---: | ---: | ---: |")
    for section in SECTIONS:
        values = [sample[section][0] for sample in measurements]
        print("| " + " | ".join([section, *(f"{ratio:.2f}" for ratio in values)]) + " |")
    for proof, sample in zip(proofs, measurements):
        for section, (ratio, key) in sample.items():
            if ratio < 3:
                raise SystemExit(f"{proof.name}/{proof.mode} {section}: {key} is {ratio:.2f}:1")


if __name__ == "__main__":
    main()
