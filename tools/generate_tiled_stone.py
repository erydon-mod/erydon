#!/usr/bin/env python3
"""Generate the shared grout sprites for square-jointed stone."""

from __future__ import annotations

import argparse
from pathlib import Path
from random import Random

from PIL import Image

NATIVE_ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets"
GROUT_ROOT = Path("minecraft/textures/optifine/ctm/tiled_grout")
RESOLUTIONS = (16, 32, 64)
GROUT_COLORS = {"dark": (0, 15), "light": (255, 10)}
GROUT_BROWN = (140, 100, 60)
MAP_SUFFIXES = ("", "_n", "_s")
# LabPBR: fully rough, zero dielectric F0, no porosity/SSS or emission.
# This is also the existing 64x ashlar and herringbone grout encoding.
MATTE_SPECULAR = (0, 0, 0, 255)
# Both Collection ashlar and herringbone use 245 for the recessed joint.
GROUT_NORMAL = (128, 128, 255, 245)


def grout_albedo(size: tuple[int, int], base: int, maximum_mix: int, aged: bool) -> Image.Image:
    shades = [
        bytes(round(base + (channel - base) * mix / 100) for channel in GROUT_BROWN)
        for mix in range(maximum_mix + 1)
    ]
    random = Random(0 if aged else 3)
    pixels = bytearray()
    for _ in range(size[0] * size[1]):
        mix = random.randrange(maximum_mix + 1)
        if not aged:
            # Keep polished grout closer to its base colour while using the same palette.
            mix = min(mix, random.randrange(maximum_mix + 1))
        pixels.extend(shades[mix])
    return Image.frombytes("RGB", size, bytes(pixels))


def grout_maps(
    size: tuple[int, int], base: int, maximum_mix: int, aged: bool
) -> tuple[Image.Image, Image.Image, Image.Image]:
    # Synapheia cuts the visible strips in geometry. Full-bleed sprites keep
    # mipmaps and displaced POM samples opaque at the cut edge.
    albedo = grout_albedo(size, base, maximum_mix, aged)
    normal = Image.new("RGBA", size, GROUT_NORMAL)
    specular = Image.new("RGBA", size, MATTE_SPECULAR)
    return albedo, normal, specular


def update_image(path: Path, expected: Image.Image, write: bool) -> bool:
    if path.is_file():
        with Image.open(path) as existing:
            if existing.mode == expected.mode and existing.size == expected.size:
                if existing.tobytes() == expected.tobytes():
                    return False
    if write:
        path.parent.mkdir(parents=True, exist_ok=True)
        expected.save(path, format="PNG", optimize=True)
    return True


def update_assets(assets: Path, write: bool) -> int:
    count = 0
    for resolution in RESOLUTIONS:
        destination = assets / GROUT_ROOT / str(resolution)
        size = (resolution, resolution)
        for finish in ("polished", "aged"):
            for color, (base, maximum_mix) in GROUT_COLORS.items():
                maps = grout_maps(size, base, maximum_mix, aged=finish == "aged")
                for suffix, image in zip(MAP_SUFFIXES, maps, strict=True):
                    path = destination / f"{finish}_{color}{suffix}.png"
                    count += update_image(path, image, write)
    return count


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, default=NATIVE_ASSETS)
    parser.add_argument("--write", action="store_true", help="Update the generated PNGs.")
    args = parser.parse_args()
    count = update_assets(args.assets.resolve(), args.write)
    action = "updated" if args.write else "missing or different"
    print(f"Shared tiled grout: {count} PNGs {action}.")
    return int(count > 0 and not args.write)


if __name__ == "__main__":
    raise SystemExit(main())
