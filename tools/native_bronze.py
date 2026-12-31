"""Build a disposable 1.20.1 native-resolution LabPBR correction, never an installed pack."""
import hashlib
import io
import json
from pathlib import Path
import tempfile

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
# Paths and all three raw inputs. Do not infer masks from names or colour alone.
SOURCE = "f1e3e85b61aa1ee01f297826c08a06bad1fbc948a0aefae4c1d37d120a3daad6"
PAINT = {(229, 160, 29, 255), (229, 162, 34, 255)}
PLACEHOLDER = (255, 0, 0, 255)


def mask(bronze, grout, specular):
    """Equivalent to MetallicMaterials.nativeBronzeCoverage on the audited originals."""
    if any(image.size != (16, 16) for image in (bronze, grout, specular)):
        raise ValueError("Only the native 16x tile layout is eligible")
    if specular.getcolors() != [(256, PLACEHOLDER)]:
        raise ValueError("Explicit companion takes precedence")
    output = specular.copy()
    count = 0
    for y in range(16):
        for x in range(16):
            pos = (x, y)
            a, b = bronze.getpixel(pos), grout.getpixel(pos)
            if a == b:
                continue
            if a not in PAINT or b[3] != 255:
                raise ValueError("Unrecognised bronze/grout pair")
            output.putpixel(pos, (255, 255, 0, 255))  # LabPBR albedo metal, no emission
            count += 1
    if not 0 < count < 256:
        raise ValueError("Expected a mixed stone/bronze tile")
    return output, count


def build(assets, destination):
    if destination.exists():
        raise FileExistsError(destination)
    inputs = sorted((p.relative_to(assets) for p in assets.rglob("*_s.png")
                     if "_herringbone_bronze" in str(p.relative_to(assets))
                     or "_weave_bronze" in str(p.relative_to(assets))), key=Path.as_posix)
    digest = hashlib.sha256()
    total = 0
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        stage = Path(temp) / "layer"
        for spec in inputs:
            bronze = spec.with_name(spec.name.removesuffix("_s.png") + ".png")
            grout = Path(bronze.as_posix().replace("_bronze", "_grout"))
            images = []
            for name in (bronze, grout, spec):
                raw = (assets / name).read_bytes()
                digest.update(name.as_posix().encode())
                digest.update(raw)
                with Image.open(io.BytesIO(raw)) as image:
                    images.append(image.convert("RGBA"))
            output, count = mask(*images)
            target = stage / "assets" / spec
            target.parent.mkdir(parents=True, exist_ok=True)
            output.save(target)
            with Image.open(target) as saved:
                if saved.mode != "RGBA" or output.tobytes() != saved.tobytes():
                    raise ValueError(f"Readback failed: {spec}")
            total += count
        if len(inputs) != 1443 or total != 71631 or digest.hexdigest() != SOURCE:
            raise ValueError("Incomplete or changed native catalogue. Review before generating.")
        (stage / "pack.mcmeta").write_text(json.dumps({"pack": {
            "pack_format": 15, "description": "ERYDON native 16x bronze LabPBR review only"
        }}) + "\n", encoding="utf-8")
        stage.rename(destination)
    return len(inputs), total


if __name__ == "__main__":
    directory = ROOT / "build" / "native-bronze-review"
    tiles, pixels = build(ROOT / "src/main/resources/assets", directory)
    print(f"ERYDON_NATIVE_BRONZE tiles={tiles} metalPixels={pixels} directory={directory}")
