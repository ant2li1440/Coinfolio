"""The store's icon (512x512) and feature graphic (1024x500), drawn from the app's own icon, picture and type.

Usage: python3 store-graphics.py app/src/main/res <folder> <picture>, for example hero_dark_3. Needs Pillow.
"""
import sys
from PIL import Image, ImageDraw, ImageFont

RES, OUT = sys.argv[1], sys.argv[2]

# app/src/main/res/drawable/ic_coinfolio.xml, whose square here fills the picture: Google Play rounds it itself.
SHAPES = [
    ("#B99AFF", 1, [(24, 7), (40, 24), (24, 22)]), ("#EDE6FF", 1, [(24, 7), (24, 22), (8, 24)]),
    ("#854BFA", 1, [(8, 24), (24, 22), (24, 41)]), ("#7339ED", 1, [(24, 22), (40, 24), (24, 41)]),
    ("#91C7FF", 1, [(24, 7), (27, 20), (24, 22), (21, 20)]),
    ("#FFFFFF", .8, [(8, 24), (24, 22), (40, 24), (24, 25)]),
]


def icon(size, times=8):
    side = size * times
    picture = Image.new("RGBA", (side, side), "#18213B")
    unit = side / 44
    for colour, alpha, points in SHAPES:
        layer = Image.new("RGBA", picture.size)
        fill = tuple(int(colour[i:i + 2], 16) for i in (1, 3, 5)) + (round(alpha * 255),)
        ImageDraw.Draw(layer).polygon([((x - 2) * unit, (y - 2) * unit) for x, y in points], fill=fill)
        picture = Image.alpha_composite(picture, layer)
    return picture.convert("RGB").resize((size, size), Image.LANCZOS)


def banner(art):
    picture = Image.open(f"{RES}/drawable-nodpi/{art}.webp").convert("RGB")
    height = round(picture.width * 500 / 1024)
    top = (picture.height - height) // 2
    picture = picture.crop((0, top, picture.width, top + height)).resize((2048, 1000), Image.LANCZOS)
    shade = Image.new("L", (2048, 1000))
    for y in range(1000):
        near = max(0, 1 - abs(y - 500) / 420)
        ImageDraw.Draw(shade).line([(0, y), (2048, y)], fill=round(255 * (.34 + .46 * near)))
    picture = Image.composite(Image.new("RGB", picture.size, "#12070A"), picture, shade)
    draw = ImageDraw.Draw(picture)
    gold, cream = "#D9B36C", "#F6ECDD"
    word = ImageFont.truetype(f"{RES}/font/cormorant_semibold.ttf", 330)
    draw.text((1024, 480), "Coinfolio", font=word, fill=cream, anchor="mm")
    for y in (262, 738):
        draw.line([(1024 - 330, y), (1024 - 46, y)], fill=gold, width=4)
        draw.line([(1024 + 46, y), (1024 + 330, y)], fill=gold, width=4)
        draw.polygon([(1024, y - 20), (1044, y), (1024, y + 20), (1004, y)], outline=gold, width=4)
    return picture.resize((1024, 500), Image.LANCZOS)


icon(512).save(f"{OUT}/icon.png", optimize=True)
banner(sys.argv[3]).save(f"{OUT}/feature-graphic.png", optimize=True)
