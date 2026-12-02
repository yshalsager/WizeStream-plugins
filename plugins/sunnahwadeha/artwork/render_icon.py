# SPDX-License-Identifier: AGPL-3.0-only
"""Keep the official calligraphy/ornament, removing the cream matte and black field."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
source = Image.open(root / 'website-icon.png').convert('RGBA')
assert source.size == (180, 180), 'Review the extraction if the upstream icon changes'
alpha = Image.new('L', source.size)
pixels = []
for y in range(180):
    for x in range(180):
        r, g, b, a = source.getpixel((x, y))
        inside = (x - 89.5) ** 2 + (y - 89.5) ** 2 <= 70 ** 2
        white = (min(r, g, b) - 24) / 231
        gold = (r - b - 12) / 88
        pixels.append(round(a * max(0, min(1, max(white, gold)))) if inside else 0)
alpha.putdata(pixels)
assert alpha.getextrema() == (0, 255)
assert 2000 < sum(v > 200 for v in pixels) < 12000, 'Preserve the mark, not a solid disk'
mark = alpha.crop(alpha.getbbox()).resize((216, 216), Image.Resampling.LANCZOS)
canvas = Image.new('L', (256, 256))
canvas.paste(mark, (20, 20))
icon = Image.new('RGBA', canvas.size)
icon.putalpha(canvas)
icon.save(root.parent / 'src/main/resources/icon.png')
