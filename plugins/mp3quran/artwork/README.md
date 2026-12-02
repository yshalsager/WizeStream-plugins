# MP3Quran service mark

Source: **https://www.mp3quran.net/img/logo2.png**, referenced by the official website's header. `website-logo.png` is the unchanged downloaded image, SHA-256 `ac3a69a81a3b8d9c83ab644651b045737f7a330cb5fd42ba89107c0cbf4677ca`. It also matches the existing Grayjay plugin's logo.

The packaged icon keeps the original right-hand circular play/speech-bubble mark, not the horizontal wordmark. WizeStream tints service icons, so the white speech-bubble interior becomes transparent and the blue/orange parts become one foreground color. The original geometry and antialias coverage are retained, enlarged with padding to 256 × 256. Shipping the opaque multicolor original would become a solid silhouette under host tinting.

Regenerate from the repository root with Python/Pillow:

```sh
python3 plugins/mp3quran/artwork/render_icon.py
```

The renderer includes shape/alpha assertions. The PNG is checked in; normal Gradle builds need neither Pillow nor network access.

Artwork/branding remains owned by the website's respective rights holders. No license grant was supplied with this asset, and it is not relabeled as original AGPL artwork. Redistribution/branding permission must be reviewed before public release; the conversion script is separate AGPL provider code.
