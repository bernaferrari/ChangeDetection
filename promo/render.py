# /// script
# requires-python = ">=3.12"
# dependencies = ["skia-python==144.1", "numpy>=2", "pillow"]
# ///
"""Run with uv run promo/render.py. Pass --proof for the storyboard."""

from pathlib import Path
import subprocess
import sys
import math
import skia as sk
from PIL import Image
from score import soundtrack

root = Path(__file__).resolve().parents[1]
out = root / "output" / "promo" / "final"
out.mkdir(parents=True, exist_ok=True)
assets = root / "store-listing/en-US/raw/phone/light"
shots = [
    sk.Image.open(str(next(assets.glob(p + "-*.png"))))
    for p in ("00", "01", "02", "02b", "03")
]
logo = sk.Image.open(str(root / "website/public/logo.png"))
bold, medium = [
    sk.Typeface.MakeFromFile(str(root / f"website/app/fonts/gsf_{name}.ttf"))
    for name in ("display_bold", "medium")
]
white, yellow, ink, blue = 0xFFFFFFFF, 0xFFFFDF42, 0xFF092665, 0xFF174ECF
linear = sk.SamplingOptions(sk.FilterMode.kLinear)
times = [0, 2.5, 5, 7.5, 10.5, 12.5, 14.5, 17]


def ease(t):
    return 1 - (1 - min(1, max(0, t))) ** 4


def paint(color, stroke=0):
    p = sk.Paint(Color=color, AntiAlias=True)
    if stroke:
        p.setStyle(sk.Paint.kStroke_Style)
        p.setStrokeWidth(stroke)
        p.setStrokeCap(sk.Paint.kRound_Cap)
    return p


def box(x, y, w, h, r, color, stroke=0):
    c.drawRoundRect(sk.Rect.MakeXYWH(x, y, w, h), r, r, paint(color, stroke))


def shadow(x, y, w, h, r):
    p = paint(0x48001D66)
    p.setMaskFilter(sk.MaskFilter.MakeBlur(sk.kNormal_BlurStyle, 32))
    c.drawRoundRect(sk.Rect.MakeXYWH(x, y + 28, w, h), r, r, p)


def label(word, x, y, size, color=white, face=bold, mark=None, limit=935):
    font = sk.Font(face, size)
    font.setSubpixel(True)
    font.setHinting(sk.FontHinting.kNone)
    if font.measureText(word) > limit:
        size *= limit / font.measureText(word)
        font.setSize(size)
    w = font.measureText(word)
    c.save()
    c.translate(x, y)

    def draw(col):
        c.drawString(word, -w / 2, size * 0.343, font, paint(col))

    draw(color)
    if mark is not None:
        length = w + 0.3 * size
        c.clipRect(
            sk.Rect.MakeXYWH(-length / 2 - 5, -size, length * ease(mark) + 5, 2 * size)
        )
        c.save()
        c.rotate(-1.6)
        box(-length / 2, -0.51 * size, length, 1.08 * size, 6, yellow)
        c.restore()
        draw(ink)
    c.restore()


def image(im, x, y, w, h, r, src=None):
    rect = sk.Rect.MakeXYWH(x, y, w, h)
    c.save()
    c.clipRRect(sk.RRect.MakeRectXY(rect, r, r), True)
    c.drawImageRect(im, src or sk.Rect.MakeWH(im.width(), im.height()), rect, linear)
    c.restore()


def background(i, t):
    light = i in (2, 6)
    colors = (
        [0xFFFAFCFF, 0xFFDEEBFF]
        if light
        else [0xFF224891, 0xFF071743]
        if i in (0, 4)
        else [0xFF639AFF, 0xFF1446CC]
    )
    p = sk.Paint(
        Shader=sk.GradientShader.MakeLinear([(W * 0.25, 0), (W * 0.72, H)], colors)
    )
    c.drawPaint(p)
    x, y = (W * 0.74, H * 0.6) if wide else (540, 1130)
    for n in range(6):
        radius = 310 + n * 156 + t * 32
        c.drawCircle(x, y, radius, paint(0x14274DD4 if light else 0x21FFFFFF, 2))
    for n in range(3):
        a = t * 0.22 + 2.1 * n + i
        r = 466 + 156 * n + t * 32
        c.drawCircle(
            x + r * math.cos(a),
            y + r * math.sin(a),
            10,
            paint(yellow if n == 1 else 0x99FFFFFF),
        )


def opener(t):
    # A stylized listing for the same display as the in-app comparison.
    c.save()
    c.translate(1400 if wide else 540, 550 if wide else 1130)
    s = (0.86 if wide else 1) * (0.96 + 0.04 * ease(t / 0.5) + t * 0.015)
    c.scale(s, s)
    c.rotate(-4 + 2 * t)
    shadow(-390, -400, 780, 800, 64)
    box(-390, -400, 780, 800, 64, white)
    for j in range(3):
        c.drawCircle(
            -320 + j * 42, -340, 12, paint([0xFF95AFF7, 0xFFC0D3FF, 0xFFD6E5FF][j])
        )
    box(-335, -284, 670, 392, 36, 0xFFEDF2FF)
    box(-40, 6, 80, 66, 6, 0xFFA1ACBF)
    box(-104, 61, 208, 13, 6, 0xFF8896AF)
    box(-235, -229, 470, 265, 17, 0xFF192136)
    c.drawRoundRect(
        sk.Rect.MakeXYWH(-221, -215, 442, 237),
        6,
        6,
        sk.Paint(
            Shader=sk.GradientShader.MakeLinear(
                [(-220, -210), (220, 20)], [0xFF588AFF, 0xFFB350FF]
            )
        ),
    )
    label("Lumen 27 Display", 0, 186, 53, ink, medium)
    label("$1,599.00", 0, 289, 94, ink)
    c.translate(287, -260)
    for start in (0.38, 1.08, 1.78):
        u = (t - start) / 0.68
        if 0 < u < 1:
            c.drawCircle(
                0,
                0,
                112 + 140 * ease(u),
                paint((int(210 * (1 - u)) << 24) | 0xFFDF42, 9),
            )
            c.rotate(360 * ease(u))
    c.drawCircle(0, 0, 112, paint(yellow))
    c.drawArc(sk.Rect.MakeXYWH(-53, -53, 106, 106), 5, 292, False, paint(ink, 15))
    path = sk.Path().moveTo(5, -52).lineTo(51, -79).lineTo(47, -24).close()
    c.drawPath(path, paint(ink))
    c.restore()


def device(i, t):
    idx = {1: 1, 2: 0, 3: 2, 4: 3, 5: 4}[i]
    im = shots[idx]
    c.save()
    x = 1410 if wide else 540
    y = 120 if wide else 748
    if i == 2:
        y = 220 if wide else 830
    slide = 1 - ease(t / 0.62)
    c.translate(x + slide * 230, y + slide * 410 - t * 19)
    c.rotate(slide * 9 + (1.8 - t * 1.3 if i == 1 else 0))
    w = (780 if wide else 910) * (1 + 0.017 * t)
    if i == 2:
        w = 848 if wide else 946
    s = w / 1080
    c.scale(s, s)
    c.translate(-540, 0)
    if i == 2:
        shadow(42, 0, 996, 792, 80)
        image(im, 42, 0, 996, 792, 80, sk.Rect.MakeXYWH(42, 568, 996, 792))
    else:
        shadow(-14, -14, 1108, 2368, 80)
        box(-14, -14, 1108, 2368, 80, white)
        image(im, 0, 0, 1080, 2340, 68)
        # Lift the precise comparison from the capture, keeping its labels intact.
        if i >= 3:
            left, top, width, height = {
                3: (32, 517, 1008, 568),
                4: (150, 517, 898, 390),
                5: (32, 599, 1016, 267),
            }[i]
            amount = ease((t - 0.52) / 0.52)
            if amount:
                box(left, top, width, height, 42, 0xFFE4EFFF)
                c.drawRoundRect(
                    sk.Rect.MakeWH(1080, 2340),
                    68,
                    68,
                    paint((int(85 * amount) << 24) | 0x0A2150),
                )
                c.translate(
                    left + width / 2 + ((540 - left - width / 2) * 0.55) * amount,
                    top + height / 2 + (29 if i == 3 else 5) * amount,
                )
                zoom = 1 + (0.20 if i == 4 else 0.115) * amount
                c.scale(zoom, zoom)
                shadow(-width / 2, -height / 2, width, height, 42)
                image(
                    im,
                    -width / 2,
                    -height / 2,
                    width,
                    height,
                    42,
                    sk.Rect.MakeXYWH(left, top, width, height),
                )
    c.restore()


def identity(t, last):
    x = W / 2 if last else (1410 if wide else 540)
    y = (290 if wide else 625) if last else (515 if wide else 1110)
    c.save()
    c.translate(x, y + 90 * (1 - ease(t / 0.53)))
    size = (270 if wide else 315) if last else 426
    size *= 0.83 + 0.17 * ease(t / 0.46) + 0.014 * t
    c.rotate((1 - ease(t / 0.57)) * -18)
    shadow(-size / 2, -size / 2, size, size, size * 0.23)
    if last:
        image(logo, -size / 2, -size / 2, size, size, size * 0.23)
    else:
        box(-size / 2, -size / 2, size, size, 98, blue)
        c.save()
        c.translate(0, 35 * (ease((t - 0.33) / 0.28) - 1))
        box(-75, -129, 150, 201, 75, white, 27)
        c.restore()
        box(-121, -22, 242, 171, 31, yellow)
        c.drawCircle(0, 49, 23, paint(ink))
        box(-10, 52, 20, 56, 10, ink)
    c.restore()
    if last:
        label(
            "ChangeDetection",
            x,
            y + 280 + 60 * (1 - ease((t - 0.12) / 0.42)),
            120,
            white,
            limit=W * 0.88,
        )
        label(
            "Get it on Google Play",
            x,
            y + 466 + 60 * (1 - ease((t - 0.33) / 0.43)),
            65,
            white,
            medium,
            (t - 0.48) / 0.58,
        )
    else:
        label("No account. No ads.", x, y + 355, 56, ink, medium)


def scene(i, t):
    background(i, t)
    if i == 7:
        identity(t, True)
        return
    a, b = [
        ("Still hitting", "refresh?"),
        ("Watch a", "web page."),
        ("Get an", "alert."),
        ("See the", "price drop."),
        ("Back in", "stock."),
        ("Deadline", "moved."),
        ("Checks run", "on your phone."),
    ][i]
    x, y = (485, 452) if wide else (540, 308)
    size = 146 if wide else 156
    color = ink if i in (2, 6) else white
    for n, word in enumerate((a, b)):
        offset = (1 - ease((t + 0.16 - n * 0.09) / 0.52)) * 95
        label(
            word,
            x,
            y + n * size * 1.1 + offset,
            size,
            color,
            mark=(t - 0.21) / 0.47 if n else None,
            limit=818 if wide else 884,
        )
    if i == 0:
        opener(t)
    elif i == 6:
        identity(t, False)
    else:
        device(i, t)


def draw(t):
    i = sum(t >= v for v in times) - 1
    u = t - times[i]
    if i and u < 0.32:
        scene(i - 1, t - times[i - 1])
        c.save()
        r = math.hypot(W, H) * ease(u / 0.35)
        cx, cy = (W * 0.74, H * 0.52) if wide else (540, 1090)
        c.drawCircle(cx, cy, r, paint(yellow))
        c.clipPath(sk.Path().addCircle(cx, cy, max(0, r - 65)), True)
        scene(i, u)
        c.restore()
    else:
        scene(i, u)
    return surface.makeImageSnapshot().tobytes()


proof = "--proof" in sys.argv
if not proof:
    soundtrack(out / "score.wav")
for wide in (False, True):
    W, H = (1920, 1080) if wide else (1080, 1920)
    surface = sk.Surface(W, H)
    c = surface.getCanvas()
    name = "widescreen" if wide else "vertical"
    background(3, 1)
    device(3, 1.4)
    x, y = (490, 320) if wide else (540, 173)
    image(logo, x - 281, y - 52, 104, 104, 24)
    label("ChangeDetection", x + 69, y, 55)
    label("Stop", x, y + 179, 168)
    label("refreshing.", x, y + 363, 159, mark=1, limit=810 if wide else 875)
    surface.makeImageSnapshot().save(str(out / f"cover-{name}.png"), sk.kPNG)
    if proof:
        board = Image.new("RGB", (W // 5 * 4, H // 5 * 2))
        for j, start in enumerate(times):
            frame = Image.frombytes("RGBA", (W, H), draw(start + 1.47), "raw", "RGBA")
            board.paste(
                frame.resize((W // 5, H // 5)), (j % 4 * W // 5, j // 4 * H // 5)
            )
        board.save(out / f"{name}.png")
        continue
    fps = 60
    proc = subprocess.Popen(
        [
            "ffmpeg",
            "-loglevel",
            "error",
            "-y",
            "-f",
            "rawvideo",
            "-pix_fmt",
            "rgba",
            "-s",
            f"{W}x{H}",
            "-r",
            str(fps),
            "-i",
            "-",
            "-i",
            str(out / "score.wav"),
            "-c:v",
            "libx264",
            "-preset",
            "veryfast",
            "-crf",
            "16",
            "-pix_fmt",
            "yuv420p",
            "-c:a",
            "aac",
            "-b:a",
            "256k",
            "-movflags",
            "+faststart",
            str(out / f"ChangeDetection-{name}.mp4"),
        ],
        stdin=subprocess.PIPE,
    )
    for n in range(20 * fps):
        proc.stdin.write(draw(n / fps))
    proc.stdin.close()
    if proc.wait():
        raise RuntimeError("Encoding failed")
