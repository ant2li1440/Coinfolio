"""The store's feature graphic (1024x500), drawn from the app's own picture and type.

Usage: python3 store-graphics.py app/src/main/res <folder> <picture>, for example hero_dark_3. Needs Pillow.
"""
import sys
from PIL import Image, ImageDraw, ImageFont

RES, OUT = sys.argv[1], sys.argv[2]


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


banner(sys.argv[3]).save(f"{OUT}/feature-graphic.png", optimize=True)
