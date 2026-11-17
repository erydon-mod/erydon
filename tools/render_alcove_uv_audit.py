#!/usr/bin/env python3
"""Draw an engineering UV/phase audit from AlcoveWorldUvTest's actual reports.

This is a geometry diagram, not a game screenshot or a shader appearance preview.
Requires Pillow. Run the Java regression first; no models or textures are edited.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


def font(size):
    for name in ("DejaVuSans.ttf", "segoeui.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            pass
    return ImageFont.load_default(size=size)


def uv(vertices):
    return [(vertex["localS"], vertex["localT"]) for vertex in vertices]


def panel(draw, bounds, source, primitives):
    left, top, size = bounds
    def point(value):
        return left + value[0] * size, top + (1 - value[1]) * size
    draw.rectangle((left, top, left + size, top + size), fill="#ffffff", outline="#9aa8b4", width=2)
    for step in range(1, 4):
        coordinate = step / 4
        draw.line((point((coordinate, 0)), point((coordinate, 1))), fill="#e5e9ed")
        draw.line((point((0, coordinate)), point((1, coordinate))), fill="#e5e9ed")
    polygon = uv(source)
    palette = ("#b8dbce", "#d1e7dc", "#a8cdd9", "#c4dce5", "#d1d6ed", "#e0e5f4")
    for index, primitive in enumerate(primitives):
        points = [point(value) for value in uv(primitive)]
        draw.polygon(points, fill=palette[index % len(palette)])
        draw.line(points + [points[0]], fill="#537a70", width=1)
    points = [point(value) for value in polygon]
    draw.line(points + [points[0]], fill="#203b4e", width=3)
    for value in points:
        draw.ellipse((value[0] - 3, value[1] - 3, value[0] + 3, value[1] + 3), fill="#203b4e")


def render(reports):
    canvas = Image.new("RGB", (1800, 1410), "#f5f7f9")
    draw = ImageDraw.Draw(canvas)
    draw.text((35, 20), "Alcove UV and world-phase audit — unchanged geometry", fill="#173445", font=font(31))
    draw.text((35, 65), "Actual Java geometry: three styles, three widths; regression checks all four facings.",
              fill="#405965", font=font(21))
    draw.text((35, 97), "Engineering diagram only — not a game screenshot or a POM appearance preview.",
              fill="#405965", font=font(20))
    for row, style in enumerate(("georgian", "gothic", "modern")):
        for column, width in enumerate((1, 2, 3)):
            report = json.loads((reports / f"{style}-width{width}.json").read_text(encoding="utf-8"))
            witness = report["witness"]
            x, y = 35 + column * 590, 155 + row * 395
            draw.text((x, y), f"{style.title()} · {width}-wide", fill="#173445", font=font(23))
            draw.text((x, y + 36), "Representative real crown cell; normal CTM draw", fill="#326b57", font=font(17))
            panel(draw, (x + 115, y + 65, 265), witness["source_cell"], witness["draw_primitives"])
            raw = max(report["raw_surfaces_by_facing"])
            draws = max(report["draw_primitives_by_facing"])
            draw.text((x, y + 343), f"Raw crown surfaces: {raw:,} · largest draw count: {draws:,}",
                      fill="#405965", font=font(16))
            draw.text((x, y + 367), "Four facings: phase, atlas bounds, winding and area passed.",
                      fill="#405965", font=font(16))
    draw.text((35, 1350), "Dark outline: authored visible UV surface. Colour: existing world-cell draw primitives. No POM-only geometry was added.",
              fill="#405965", font=font(18))
    draw.text((35, 1376), "This diagram does not establish shader appearance. Recessed grout still needs an in-game visual check after shader compatibility is restored.",
              fill="#405965", font=font(17))
    return canvas


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reports", type=Path, default=Path("build/reports/erydon-alcove-uv"))
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    output = args.output or args.reports / "uv-phase-review.png"
    output.parent.mkdir(parents=True, exist_ok=True)
    render(args.reports).save(output)
    print(output.resolve())


if __name__ == "__main__":
    main()
