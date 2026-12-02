# Official Ibn Uthaymeen artwork

`website-icon.png` is the unchanged official website icon downloaded from
<https://binothaimeen.net/images/favicon.ico> (PNG bytes despite the upstream suffix).
SHA-256: `b29719d955db7837201c717aa8f0c4f704db6e102e5763c9e1a133be8804ca2f`.

`render_icon.py` removes the white background and converts the original book mark
and lettering cutouts to transparent monochrome, without redrawing the artwork.
Regenerate `../src/main/resources/icon.png` with `python3 render_icon.py` (Pillow,
build/artwork tool only; not a runtime dependency).

Artwork remains the property of its original rights holders, not original AGPL
artwork. No redistribution/branding permission has been established. Review those
terms before public release; inclusion in a local test build is not permission.
