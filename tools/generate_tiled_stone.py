#!/usr/bin/env python3
"""Composite square-jointed stone from each tier's authored CTM tiles."""

from __future__ import annotations

import argparse
from pathlib import Path
from random import Random

from PIL import Image

from generate_tiled_shapes import MATERIALS

NATIVE_ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets"
CTM_ROOT = Path("minecraft/textures/optifine/ctm")
BLOCK_ROOT = Path("erydon/textures/block")
DARK_GROUT = {"calacattum", "glacium", "latmion", "mielonyx", "rosinium", "striatus"}
AGED_GROUT_VARIANCE = round(255 * 0.05)
MAP_SUFFIXES = ("", "_n", "_s")
FLAT_NORMAL = (128, 128, 255, 255)
# LabPBR: fully rough, zero dielectric F0, no porosity/SSS or emission.
# This is also the existing 64x ashlar and herringbone grout encoding.
MATTE_SPECULAR = (0, 0, 0, 255)
# Both Collection ashlar and herringbone use 255 for the stone surface and
# 245 for the joint. Apply their depth to each source pixel's original height.
GROUT_RECESS = 10


def read_source(path: Path, resolution: int, fallback: tuple[int, ...] | None = None) -> Image.Image:
    size = (resolution, resolution)
    if fallback is not None and not path.is_file():
        return Image.new("RGBA", size, fallback)
    with Image.open(path) as source:
        if source.size != size:
            raise ValueError(f"Expected {resolution}x{resolution} pixels in {path}, found {source.size}")
        return source.convert("RGBA")


def grout_mask(resolution: int, width: int) -> Image.Image:
    mask = Image.new("L", (resolution, resolution))
    mask.paste(255, (0, 0, resolution, width))
    mask.paste(255, (0, 0, width, resolution))
    return mask


def aged_grout(grout: int, resolution: int, index: int) -> Image.Image:
    random = Random(index)
    shades = bytes(
        abs(grout - random.randrange(AGED_GROUT_VARIANCE + 1))
        for _ in range(resolution * resolution)
    )
    return Image.frombytes("L", (resolution, resolution), shades).convert("RGBA")


def tiled_maps(
    source: Path, index: int, resolution: int, aged: bool, grout: int, mask: Image.Image
) -> tuple[Image.Image, Image.Image, Image.Image]:
    albedo = read_source(source / f"{index}.png", resolution)
    normal = read_source(source / f"{index}_n.png", resolution, None if aged else FLAT_NORMAL)
    specular = read_source(
        source / f"{index}_s.png",
        resolution,
        MATTE_SPECULAR if aged and resolution == 16 else None,
    )

    if aged:
        albedo.paste(aged_grout(grout, resolution, index), mask=mask)
    else:
        albedo.paste((grout, grout, grout, 255), mask=mask)
    # Keep opaque 64x colour tiles in the compact RGB format of their sources.
    if resolution == 64 and albedo.getchannel("A").getextrema() == (255, 255):
        albedo = albedo.convert("RGB")
    height = normal.getchannel("A")
    recessed = height.point(lambda value: max(0, value - GROUT_RECESS))
    normal.putalpha(Image.composite(recessed, height, mask))
    specular.paste(MATTE_SPECULAR, mask=mask)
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


def update_assets(assets: Path, resolution: int, write: bool) -> int:
    count = 0
    width = 1 if resolution == 16 else 2
    mask = grout_mask(resolution, width)
    for aged in (False, True):
        for material in MATERIALS:
            grout = 0 if material in DARK_GROUT else 255
            stem = f"{material}_aged" if aged else material
            source = assets / CTM_ROOT / stem
            destination = assets / CTM_ROOT / f"{stem}_tiled"
            for index in range(36):
                maps = tiled_maps(source, index, resolution, aged, grout, mask)
                for suffix, image in zip(MAP_SUFFIXES, maps, strict=True):
                    count += update_image(destination / f"{index}{suffix}.png", image, write)
                    if index == 0:
                        fallback = assets / BLOCK_ROOT / f"{stem}_tiled_block{suffix}.png"
                        count += update_image(fallback, image, write)
    return count


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, default=NATIVE_ASSETS)
    parser.add_argument("--resolution", type=int, choices=(16, 32, 64), default=16)
    parser.add_argument("--write", action="store_true", help="Update the generated PNGs.")
    args = parser.parse_args()
    count = update_assets(args.assets.resolve(), args.resolution, args.write)
    action = "updated" if args.write else "missing or different"
    print(f"{args.resolution}x tiled stone: {count} PNGs {action}.")
    return int(count > 0 and not args.write)


if __name__ == "__main__":
    raise SystemExit(main())
