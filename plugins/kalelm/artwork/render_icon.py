# SPDX-License-Identifier: AGPL-3.0-only
"""Preserve the complete official successor mark; only change color and padding."""
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
source = Image.open(root / 'official-logo.png').convert('RGBA')
alpha = source.getchannel('A')
assert source.width > 500 and source.height > 500 and alpha.getextrema() == (0, 255)
mark = alpha.crop(alpha.getbbox())
mark.thumbnail((224, 224), Image.Resampling.LANCZOS)
canvas = Image.new('L', (256, 256))
canvas.paste(mark, ((256 - mark.width) // 2, (256 - mark.height) // 2))
icon = Image.new('RGBA', canvas.size)
icon.putalpha(canvas)
icon.save(root.parent / 'src/main/resources/icon.png')
