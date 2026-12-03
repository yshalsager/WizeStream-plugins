# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
alpha = Image.open(root / 'official-favicon.png').convert('RGBA').getchannel('A')
mark = alpha.crop(alpha.getbbox())
mark.thumbnail((232, 232), Image.Resampling.LANCZOS)
mask = Image.new('L', (256, 256))
mask.paste(mark, ((256 - mark.width) // 2, (256 - mark.height) // 2))
icon = Image.new('RGBA', mask.size)
icon.putalpha(mask)
icon.save(root.parent / 'src/main/resources/icon.png')
