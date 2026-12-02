# SPDX-License-Identifier: AGPL-3.0-only
"""Remove the white matte; preserve the complete official calligraphy, without redrawing."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
source = Image.open(root / 'square-logo.png').convert('RGBA')
assert source.size == (200, 200)
alpha = Image.new('L', source.size)
alpha.putdata([round(a * max(0, min(1, (255 - min(r, g, b)) / 210))) for r, g, b, a in source.getdata()])
assert 1500 < sum(v > 200 for v in alpha.getdata()) < 7000
mark = alpha.crop(alpha.getbbox())
scale = min(224 / mark.width, 224 / mark.height)
mark = mark.resize((round(mark.width * scale), round(mark.height * scale)), Image.Resampling.LANCZOS)
canvas = Image.new('L', (256, 256))
canvas.paste(mark, ((256 - mark.width) // 2, (256 - mark.height) // 2))
icon = Image.new('RGBA', canvas.size)
icon.putalpha(canvas)
icon.save(root.parent / 'src/main/resources/icon.png')
