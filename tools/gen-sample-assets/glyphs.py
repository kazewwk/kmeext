"""Original rounded glyphs drawn in 96px coordinates."""

import math

from PIL import Image, ImageDraw

ICON_SIZE = 96
SUPERSAMPLE = 4
STROKE = 7


def scaled(values):
    return tuple(round(value * SUPERSAMPLE) for value in values)


def curve(start, first, second, end):
    points = []
    for step in range(17):
        t = step / 16
        u = 1 - t
        points.append(tuple(
            u**3 * a + 3 * u**2 * t * b + 3 * u * t**2 * c + t**3 * d
            for a, b, c, d in zip(start, first, second, end)
        ))
    return points


class Pen:
    def __init__(self, size):
        self.mask = Image.new("L", scaled((size, size)))
        self.draw = ImageDraw.Draw(self.mask)

    def line(self, *points):
        self.draw.line([scaled(point) for point in points], fill=255, width=STROKE * SUPERSAMPLE)
        for x, y in points:
            self.disc(x, y, STROKE / 2)

    def disc(self, x, y, radius):
        self.draw.ellipse(scaled((x - radius, y - radius, x + radius, y + radius)), fill=255)

    def ellipse(self, left, top, right, bottom):
        self.draw.ellipse(scaled((left, top, right, bottom)), outline=255, width=STROKE * SUPERSAMPLE)

    def box(self, left, top, right, bottom, radius=11):
        self.draw.rounded_rectangle(
            scaled((left, top, right, bottom)), round(radius * SUPERSAMPLE),
            outline=255, width=STROKE * SUPERSAMPLE,
        )

    def arc(self, left, top, right, bottom, start, end):
        x, y = (left + right) / 2, (top + bottom) / 2
        rx, ry = (right - left) / 2, (bottom - top) / 2
        angles = (math.radians(start + (end - start) * step / 32) for step in range(33))
        self.line(*((x + rx * math.cos(a), y + ry * math.sin(a)) for a in angles))

    def polygon(self, *points):
        self.draw.polygon([scaled(point) for point in points], fill=255)


def left(p):
    p.line((56, 22), (30, 48), (56, 74))


def back_unread(p):
    left(p)
    p.disc(70, 48, 6)


def right(p):
    p.line((36, 22), (62, 48), (36, 74))


def dots(p, y=48, gap=24, radius=5.5):
    for x in (48 - gap, 48, 48 + gap):
        p.disc(x, y, radius)


def plus(p, x=48, y=48, radius=26):
    p.line((x - radius, y), (x + radius, y))
    p.line((x, y - radius), (x, y + radius))


def search(p):
    p.ellipse(16, 16, 63, 63)
    p.line((58, 58), (74, 74))


def prism(p):
    p.line((48, 17), (79, 35), (72, 68), (48, 79), (24, 68), (17, 35), (48, 17))
    p.line((17, 35), (48, 51), (79, 35))
    p.line((48, 51), (48, 79))


def bubble(p):
    p.line(
        (27, 72), (27, 80), (41, 71),
        *curve((67, 71), (74, 71), (79, 66), (79, 59)),
        *curve((79, 30), (79, 23), (74, 18), (67, 18)),
        *curve((29, 18), (22, 18), (17, 23), (17, 30)),
        *curve((17, 59), (17, 66), (21, 70), (27, 72)),
    )


def shoulders(p, left, right, top, bottom):
    p.line(
        (right, bottom), (left, bottom),
        *curve((left, bottom - 5), (left, top - 4), (right, top - 4), (right, bottom - 5)),
        (right, bottom),
    )


def person(p):
    p.ellipse(34, 15, 62, 43)
    shoulders(p, 19, 77, 55, 77)


def people(p):
    p.ellipse(22, 17, 49, 44)
    p.arc(48, 20, 75, 43, -83, 83)
    shoulders(p, 15, 58, 54, 76)
    p.line(*curve((62, 55), (71, 55), (80, 60), (80, 71)), (80, 76))


def compass(p):
    p.ellipse(14, 14, 82, 82)
    p.line((61, 34), (54, 54), (34, 62), (42, 42), (61, 34))
    p.polygon((61, 34), (54, 54), (42, 42))


def channel(p):
    bubble(p)
    p.line((43, 32), (38, 58))
    p.line((57, 32), (52, 58))
    p.line((36, 40), (62, 40))
    p.line((34, 51), (60, 51))


def video(p):
    p.box(14, 22, 82, 74)
    p.polygon((41, 34), (41, 62), (62, 48))


def group_chat(p):
    bubble(p)
    p.disc(40, 39, 5)
    p.disc(58, 39, 5)
    p.arc(31, 49, 45, 63, 195, 345)
    p.arc(52, 49, 65, 63, 195, 345)


def add_friend(p):
    p.ellipse(20, 15, 51, 46)
    p.line((15, 77), (15, 68), (20, 59), (30, 54), (41, 54), (50, 57), (56, 63), (58, 77), (15, 77))
    plus(p, x=68, y=44, radius=12)


def scan(p):
    for x in (-1, 1):
        for y in (-1, 1):
            p.line((48 + 29 * x, 48 + 12 * y), (48 + 29 * x, 48 + 29 * y), (48 + 12 * x, 48 + 29 * y))
    p.line((33, 48), (63, 48))


def file(p):
    p.line((23, 17), (55, 17), (73, 35), (73, 79), (23, 79), (23, 17))
    p.line((55, 17), (55, 36), (73, 36))
    p.line((35, 50), (60, 50))
    p.line((35, 64), (54, 64))


def file_transfer(p):
    p.line((50, 78), (18, 78), (18, 17), (48, 17), (62, 31), (62, 39))
    p.line((47, 17), (47, 32), (62, 32))
    p.line((37, 58), (78, 58))
    p.line((66, 46), (78, 58), (66, 70))


def card(p):
    p.box(14, 23, 82, 73)
    p.line((19, 40), (77, 40))
    p.line((29, 57), (40, 57))


def pin(p):
    p.line((32, 18), (64, 18), (62, 38), (72, 52), (72, 58), (24, 58),
           (24, 52), (34, 38), (32, 18))
    p.line((48, 58), (48, 78))


def bell(p):
    p.line((20, 64), (26, 56), (28, 39), (31, 30), (37, 23), (48, 20),
           (59, 23), (65, 30), (68, 39), (70, 56), (76, 64), (20, 64))
    p.arc(40, 65, 56, 79, 5, 175)


def muted(p):
    p.line((20, 64), (26, 56), (28, 39), (30, 32))
    p.line((42, 21), (48, 20), (59, 23), (65, 30), (68, 39), (70, 52))
    p.line((20, 64), (51, 64))
    p.arc(40, 65, 56, 79, 5, 175)
    p.line((21, 17), (79, 75))


def dot(p):
    p.disc(48, 48, 15)


def away(p):
    p.ellipse(14, 14, 82, 82)
    p.line((48, 30), (48, 48), (61, 55))


def busy(p):
    p.ellipse(14, 14, 82, 82)
    p.draw.rounded_rectangle(scaled((36, 36, 60, 60)), 4 * SUPERSAMPLE, fill=255)


def dnd(p):
    p.ellipse(14, 14, 82, 82)
    p.line((34, 48), (62, 48))


def qme(p):
    bubble(p)
    p.line((48, 32), (48, 46))
    p.disc(48, 58, 3.5)


def headphones(p):
    p.arc(18, 17, 78, 78, 180, 360)
    p.line((18, 47), (18, 61))
    p.line((78, 47), (78, 61))
    p.box(14, 46, 37, 79, 10)
    p.box(59, 46, 82, 79, 10)


def typing(p):
    bubble(p)
    dots(p, y=45, gap=12, radius=3.5)


def other(p):
    p.ellipse(14, 14, 82, 82)
    dots(p, gap=12, radius=3.5)


def unread(p):
    p.line((22, 53), (48, 27), (74, 53))
    p.disc(48, 70, 5)


def new_message(p):
    p.disc(48, 26, 5)
    p.line((22, 43), (48, 69), (74, 43))


def mic(p):
    p.box(33, 14, 63, 60, 15)
    p.arc(23, 24, 73, 69, 0, 180)
    p.line((48, 69), (48, 79))
    p.line((37, 79), (59, 79))


def album(p):
    p.box(14, 19, 82, 77)
    p.line((19, 66), (36, 49), (49, 62), (61, 53), (77, 68))
    p.disc(60, 36, 5)


def camera(p):
    p.line((18, 30), (32, 30), (38, 20), (58, 20), (64, 30), (78, 30),
           (80, 34), (80, 72), (76, 77), (20, 77), (16, 72), (16, 34), (18, 30))
    p.ellipse(33, 38, 63, 68)


def red_packet(p):
    p.box(12, 23, 84, 73)
    p.line(*curve((15, 35), (31, 57), (65, 57), (81, 35)))
    p.disc(48, 52, 8)


def emoji(p):
    p.ellipse(14, 14, 82, 82)
    p.disc(36, 40, 4)
    p.disc(60, 40, 4)
    p.arc(33, 42, 63, 62, 15, 165)


def plane(p):
    p.line((77, 19), (65, 77), (45, 57), (19, 45), (77, 19))
    p.line((45, 57), (77, 19))


def keyboard(p):
    p.box(14, 23, 82, 73)
    for y in (39, 50):
        for x in (30, 42, 54, 66):
            p.disc(x, y, 2.75)
    p.line((37, 61), (59, 61))


def gear(p):
    points = []
    for tooth in range(8):
        for offset, radius in ((-22.5, 25), (-14, 25), (-10, 31), (10, 31), (14, 25)):
            angle = math.radians(tooth * 45 + offset)
            points.append((48 + radius * math.cos(angle), 48 + radius * math.sin(angle)))
    p.line(*points, points[0])
    p.ellipse(36, 36, 60, 60)


def help_icon(p):
    p.ellipse(14, 14, 82, 82)
    p.arc(37, 28, 59, 49, 180, 445)
    p.line((49, 49), (48, 54))
    p.disc(48, 66, 3.5)


def wallet(p):
    p.box(14, 23, 82, 75)
    p.line((77, 42), (62, 42), (57, 46), (57, 55), (62, 59), (77, 59))
    p.disc(65, 51, 2.5)


def folder(p):
    p.line((17, 74), (17, 25), (22, 20), (41, 20), (50, 29), (75, 29), (80, 34),
           (80, 71), (75, 76), (22, 76), (17, 74))
    p.line((18, 40), (78, 40))


def bookmark(p):
    p.line((25, 18), (71, 18), (71, 78), (48, 63), (25, 78), (25, 18))


def calendar(p):
    p.box(14, 22, 82, 80)
    p.line((18, 39), (78, 39))
    for x in (32, 64):
        p.line((x, 15), (x, 28))


def check_in(p):
    calendar(p)
    p.disc(48, 59, 5)


def checked_in(p):
    calendar(p)
    p.line((36, 59), (45, 67), (60, 52))


def group_notice(p):
    bell(p)
    p.disc(75, 23, 5)


def profile(p):
    p.box(14, 21, 82, 75)
    p.disc(38, 41, 6)
    p.arc(27, 51, 49, 65, 195, 345)
    p.line((58, 44), (68, 44))
    p.line((58, 57), (68, 57))


def close(p):
    p.line((29, 29), (67, 67))
    p.line((67, 29), (29, 67))


GLYPHS = {
    "titleBar.back": left,
    "titleBar.backUnread": back_unread,
    "titleBar.menu": dots,
    "titleBar.search": search,
    "titleBar.add": plus,
    "titleBar.logo": prism,
    "tab.message": bubble,
    "tab.contacts": people,
    "tab.discover": compass,
    "tab.me": person,
    "tab.channel": channel,
    "tab.video": video,
    "popup.groupChat": group_chat,
    "popup.addFriend": add_friend,
    "popup.scan": scan,
    "popup.fileTransfer": file_transfer,
    "popup.pay": card,
    "list.pinned": pin,
    "list.unreadDot": dot,
    "list.muted": muted,
    "chatStatus.online": dot,
    "chatStatus.away": away,
    "chatStatus.busy": busy,
    "chatStatus.dnd": dnd,
    "chatStatus.qme": qme,
    "chatStatus.listening": headphones,
    "chatStatus.typing": typing,
    "chatStatus.other": other,
    "chatTips.unread": unread,
    "chatTips.newMessage": new_message,
    "input.voice": mic,
    "input.album": album,
    "input.camera": camera,
    "input.redPacket": red_packet,
    "input.emoji": emoji,
    "input.more": plus,
    "input.send": plane,
    "input.panel": keyboard,
    "panel.file": file,
    "drawer.settings": gear,
    "drawer.help": help_icon,
    "drawer.groups": people,
    "drawer.wallet": wallet,
    "drawer.files": folder,
    "drawer.favorites": bookmark,
    "drawer.scan": scan,
    "drawer.checkIn": check_in,
    "drawer.checkedIn": checked_in,
    "drawer.back": left,
    "contacts.newFriend": add_friend,
    "contacts.groupNotice": group_notice,
    "contacts.arrow": right,
    "settings.arrow": left,
    "settings.item.profile": profile,
    "secondary.left": left,
    "secondary.right": dots,
    "dialog.close": close,
}


def icon(key, color):
    pen = Pen(ICON_SIZE)
    GLYPHS[key](pen)
    alpha = pen.mask.resize((ICON_SIZE, ICON_SIZE), Image.Resampling.LANCZOS)
    image = Image.new("RGBA", alpha.size, color)
    image.putalpha(alpha)
    return image
