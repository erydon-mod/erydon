# Mod Menu Inspiration photographs

The ten photographs are selected from the existing Oliver-credited ERYDON
website build gallery. The first three were confirmed with the website owner on
18 November 2026; seven more existing website photographs were selected for the
authorised Inspiration expansion on 21 November 2026. The original three runtime
PNGs remain byte-for-byte unchanged.

Builds and photographs by Oliver. Foliage and lanterns: Conquest. Roofs:
Mythrais. These shared credits match the website's `BuildCredits.tsx`; each
selected `app/_data/build-gallery.json` entry credits Oliver, with no additional
per-photo credit or reuse restriction recorded. The same shared credit is
displayed below the photographs in-game. These are mixed builds; exact shader
and resource-pack versions were not recorded.

All runtime images are RGB PNGs at 480 x 134 pixels. Each preserves the complete
960 x 268 website frame at half size using Lanczos downsampling. No cropping,
colour adjustment, retouching, emblems or generated scene elements were added.
The website photographs and native masters are read-only inputs.

The selection authority is the current public-site gallery manifest. Six of the
seven new website WebPs also match the output hashes in `BUILD_SCREENSHOTS.json`.
The later spiral-stair photograph is in the current gallery but absent from that
older import record; its website source hash is recorded directly below. On
21 November all ten public asset URLs returned HTTP 200, and the seven new
photos' public WebP files matched the source hashes below.

## Runtime files

| Runtime PNG under `textures/gui/inspiration` | Approved website source | PNG SHA-256 |
| --- | --- | --- |
| `estate-approach.png` | [Estate approach](https://www.erydon.co.uk/assets/builds/2026-10-27_05.39.45-960.webp) | `4d557b3bfa77fc49a2bab647f3ec2906e7a2a2504e54281b732c1f3bf4f6dd28` |
| `columned-hall.png` | [Columned hall](https://www.erydon.co.uk/assets/builds/2026-10-27_05.58.12-960.webp) | `4ba5d75dbaeae581445f99161246038f550187a4d4e9dbea892f0aab053b68a3` |
| `pool-sculpture.png` | [Sculpture beside the pool](https://www.erydon.co.uk/assets/builds/2026-10-25_13.48.40-960.webp) | `b641e67571100f3b5c4755d200c61fdb9f169e93a73edf5d9e2fce9ec6e30186` |
| `spiral-stair-tower.png` | [Spiral stair tower](https://www.erydon.co.uk/assets/builds/2026-11-01_09.01.19-960.webp) | `3e97f2523d06bbac5f50ce263de0fa04699529a27584318c60f5a83e0c13f609` |
| `garden-pavilion.png` | [Garden pavilion](https://www.erydon.co.uk/assets/builds/2026-10-27_05.08.54-960.webp) | `e6f81e62163b5fa1a8db7a23c981a3c99863a572db99f5802b4114fd1bc4b995` |
| `bridge-at-sunset.png` | [Bridge at sunset](https://www.erydon.co.uk/assets/builds/2026-10-27_05.32.53-960.webp) | `36b602289133849803049264640d888c7902e50cdb25a5482fdb3d355513218e` |
| `courtyard-from-above.png` | [Courtyard from above](https://www.erydon.co.uk/assets/builds/2026-10-27_05.46.00-960.webp) | `d46b4f72417a8c29b6a7380202f652a4a0196452093ce3f1442a450f1dc766e8` |
| `blue-gallery.png` | [Blue gallery](https://www.erydon.co.uk/assets/builds/2026-10-25_13.35.35-960.webp) | `6689816b93b1a0a9dbbe86ee0371091e3bbb0b148e06dd6dad30bc51a036f05f` |
| `library-table.png` | [Library table](https://www.erydon.co.uk/assets/builds/2026-10-25_13.44.23-960.webp) | `4d5fa51646777773f9f4739153ed5aefd6c06ed8a6452d609e637be6171839fc` |
| `tiled-atrium.png` | [Tiled atrium](https://www.erydon.co.uk/assets/builds/2026-10-25_13.39.14-960.webp) | `7c2a3dde30151e574de6fdd6dcbe7c6fa0dab6b912b8fe1fe113a67f5a8d5490` |

## New image captions and source hashes

| Runtime PNG | Gallery ID | Caption | Website WebP SHA-256 |
| --- | --- | --- | --- |
| `spiral-stair-tower.png` | `build-20261101-090119` | Two spiral staircases inside an octagonal stone tower. | `295a6735bb2915620e1cf6f83c950b55a9744b72f63adcfa5bd9f290f677f16e` |
| `garden-pavilion.png` | `build-20261027-050854` | Fluted columns and carved capitals above the garden steps. | `e51b5b3dc0161f451463abf1272bc5f4f25b8b333bf87f80b06e9a309dfe446e` |
| `bridge-at-sunset.png` | `build-20261027-053253` | Stone arches, balustrades and finials beside the water at sunset. | `eacae97c054700ccaec18445f13326f651980d8771ca0ae05302c757be47b7c0` |
| `courtyard-from-above.png` | `build-20261027-054600` | A tiered fountain within a courtyard of columns and balconies. | `3d7b895e901b63e182f324c2734bd048f52bea2cfb2e0f261ccb38edd1438e85` |
| `blue-gallery.png` | `build-20261025-133535` | Blue-patterned walls and tall windows around a reflective hall. | `2797fa84139193ca7d7aa11b0f2b9abd4c0017b9f2500adc935988c4270ae59a` |
| `library-table.png` | `build-20261025-134423` | A table and high-backed chairs between columns and book-lined walls. | `301c60fc1af74ee8dbe62f5f5fc7d826e0b1b824102201271e370de5167c35da` |
| `tiled-atrium.png` | `build-20261025-133914` | An upper-level view across columns and a patterned atrium floor. | `da726ecbe585b5d0ff36cb66822f1f1c6b44a7dec039962ac7cbe0c533e4ff9f` |

## Reproducing the seven new PNGs

Exports were prepared with Pillow 12.1.1 and libwebp 1.6.0.
Decode each recorded website WebP to RGB, resize the entire image to `(480, 134)`
with `Image.Resampling.LANCZOS`, then save as PNG with `optimize=False` and
`compress_level=9`, without PNG metadata. Repeated in-memory conversions produced
identical bytes; each written file was reopened to verify its dimensions and
mode. Verify the hashes above when reproducing exports with another library
version. Retain each complete frame and the shared credits in future exports.
