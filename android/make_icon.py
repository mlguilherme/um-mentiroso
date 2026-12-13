#!/usr/bin/env python3
"""Ícone do Um! Mentiroso: leque de cartas, uma virada para baixo com olho, faixa UM! MENTIROSO."""
import math
import os
from PIL import Image, ImageDraw, ImageFont

APP = os.path.dirname(os.path.abspath(__file__))
S = 1024
COLORS = [(214, 40, 57), (245, 176, 0), (32, 160, 84), (30, 110, 200)]
SYMBOLS = ["7", "⊘", "◉", "?"]
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"


def rounded(draw, box, radius, **kw):
    draw.rounded_rectangle(box, radius=radius, **kw)


def make_card(color, symbol):
    w, h = 380, 560
    card = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(card)
    rounded(d, (6, 6, w - 6, h - 6), 52, fill=(255, 255, 255, 255))
    rounded(d, (26, 26, w - 26, h - 26), 40, fill=color + (255,))
    # oval diagonal original
    oval = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    od = ImageDraw.Draw(oval)
    od.ellipse((w * 0.08, h * 0.20, w * 0.92, h * 0.80), fill=(255, 255, 255, 255))
    oval = oval.rotate(24, resample=Image.BICUBIC, center=(w / 2, h / 2))
    card.alpha_composite(oval)
    d = ImageDraw.Draw(card)
    font = ImageFont.truetype(FONT, 190 if len(symbol) == 1 else 150)
    d.text((w / 2, h / 2), symbol, font=font, fill=color + (255,), anchor="mm",
           stroke_width=3, stroke_fill=(255, 255, 255, 255))
    small = ImageFont.truetype(FONT, 64)
    d.text((58, 62), symbol, font=small, fill=(255, 255, 255, 255), anchor="mm")
    d.text((w - 58, h - 62), symbol, font=small, fill=(255, 255, 255, 255), anchor="mm")
    return card


def build():
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # fundo azul-noite com gradiente simples
    for y in range(S):
        t = y / S
        r = int(26 + 14 * t)
        g = int(10 + 8 * t)
        b = int(48 + 30 * t)
        d.line([(0, y), (S, y)], fill=(r, g, b, 255))
    # brilho dourado subtil
    for i in range(46):
        x = (i * 173) % S
        y = (i * 311) % S
        d.ellipse((x, y, x + 7, y + 7), fill=(255, 214, 120, 110))

    angles = [24, 8, -8, -24]
    offsets = [-265, -92, 92, 265]
    for color, symbol, angle, offset in zip(COLORS, SYMBOLS, angles, offsets):
        card = make_card(color, symbol)
        rotated = card.rotate(angle, resample=Image.BICUBIC, expand=True)
        cx = S // 2 + offset
        cy = int(S * 0.52)
        img.alpha_composite(rotated, (cx - rotated.width // 2, cy - rotated.height // 2))

    d = ImageDraw.Draw(img)
    # olho que tudo vê (original): elipse branca, íris roxa, pupila
    ex, ey, ew, eh = S / 2, S * 0.30, S * 0.46, S * 0.24
    d.ellipse((ex - ew / 2, ey - eh / 2, ex + ew / 2, ey + eh / 2),
              fill=(255, 255, 255, 255), outline=(255, 205, 84, 255), width=10)
    d.ellipse((ex - S * 0.085, ey - S * 0.085, ex + S * 0.085, ey + S * 0.085),
              fill=(123, 45, 139, 255))
    d.ellipse((ex - S * 0.038, ey - S * 0.038, ex + S * 0.038, ey + S * 0.038),
              fill=(10, 6, 24, 255))
    d.ellipse((ex + S * 0.02, ey - S * 0.055, ex + S * 0.055, ey - S * 0.02),
              fill=(255, 255, 255, 255))
    # faixa com UM! MENTIROSO
    rounded(d, (S * 0.10, S * 0.78, S * 0.90, S * 0.94), 70, fill=(20, 8, 38, 235),
            outline=(255, 205, 84, 255), width=8)
    font = ImageFont.truetype(FONT, 74)
    d.text((S / 2, S * 0.862), "UM! MENTIROSO", font=font, fill=(255, 255, 255, 255), anchor="mm")
    return img


def main():
    icon = build()
    os.makedirs(os.path.join(APP, "assets"), exist_ok=True)
    icon.save(os.path.join(APP, "assets", "icon_source.png"))
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, size in densities.items():
        folder = os.path.join(APP, "res", "mipmap-" + name)
        os.makedirs(folder, exist_ok=True)
        icon.resize((size, size), Image.LANCZOS).save(os.path.join(folder, "ic_launcher.png"))
    # foreground adaptativo (só o leque, com margem de segurança)
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    inner = icon.resize((int(S * 0.78), int(S * 0.78)), Image.LANCZOS)
    fg.alpha_composite(inner, (int(S * 0.11), int(S * 0.11)))
    folder = os.path.join(APP, "res", "mipmap-xxxhdpi")
    fg.resize((432, 432), Image.LANCZOS).save(os.path.join(folder, "ic_launcher_foreground.png"))
    # cor de fundo do adaptive icon
    values = os.path.join(APP, "res", "values")
    os.makedirs(values, exist_ok=True)
    with open(os.path.join(values, "colors.xml"), "w", encoding="utf-8") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                '    <color name="ic_launcher_background">#0D1B3E</color>\n</resources>\n')
    print("Ícone Um! Mentiroso gerado.")


if __name__ == "__main__":
    main()
