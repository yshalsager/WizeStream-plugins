# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path

from PIL import Image

root = Path(__file__).resolve().parent
alpha = Image.open(root / 'official-icon.png').convert('RGBA').getchannel('A')
mark = alpha.crop(alpha.getbbox()).resize((224, 132), Image.Resampling.LANCZOS)
canvas = Image.new('L', (256, 256))
canvas.paste(mark, ((256 - mark.width) // 2, (256 - mark.height) // 2))
icon = Image.new('RGBA', canvas.size)
icon.putalpha(canvas)
icon.save(root.parent / 'src/main/resources/icon.png')
