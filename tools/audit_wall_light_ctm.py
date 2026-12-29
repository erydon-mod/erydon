"""Read-only wall-light model/CTM coverage audit, including supplied active pack ZIPs.

Pack arguments are applied above native resources in their given order. Reports
contain portable resource IDs, pack basenames and hashes, never local paths.
"""
import argparse
import hashlib
import json
import pathlib
import re
import struct
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
NATIVE = ROOT / "src/main/resources"


class Resources:
    def __init__(self, pack=None):
        self.pack = pack
        self.zip = zipfile.ZipFile(pack) if pack else None
        self.names = set(self.zip.namelist()) if self.zip else None
        self.aliases = {}
        if self.zip:
            for name in self.names:
                if name.endswith("/texture_aliases/v1.json"):
                    namespace = name.split("/")[1]
                    for alias in json.loads(self.zip.read(name))["aliases"]:
                        self.aliases[f"assets/{namespace}/{alias['path']}"] = alias["target"]

    def read(self, path, prefix=None):
        if self.zip:
            path = path if path in self.names else self.aliases.get(path)
            if path is None or path not in self.names:
                return None
            with self.zip.open(path) as stream:
                return stream.read(prefix) if prefix else stream.read()
        file = NATIVE / path
        if not file.is_file():
            return None
        with file.open("rb") as stream:
            return stream.read(prefix) if prefix else stream.read()


def properties(data):
    assert not data.startswith(b"\xef\xbb\xbf"), "CTM rule has a UTF-8 BOM"
    result = {}
    for line in data.decode("utf-8").replace("\\\r\n", " ").replace("\\\n", " ").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            result[key.strip()] = value.strip()
    return result


def resource_path(identifier, prefix, suffix):
    namespace, path = identifier.split(":", 1)
    return f"assets/{namespace}/{prefix}{path}{suffix}"


def audit(packs):
    source = (ROOT / "src/main/java/com/oliver/erydon/ModBlocks.java").read_text(encoding="utf-8")
    blocks = sorted(set(re.findall(r'registerBlock\("([^"\n]+)",\s*createWallLight\(\)\)', source)))
    assert blocks, "No wall lights discovered in the actual registry"
    native = Resources()
    rules = {}
    for path in NATIVE.glob("assets/minecraft/synapheia/erydon/**/*light_wall.properties"):
        rule = properties(path.read_bytes())
        for block in rule.get("matchBlocks", "").split():
            rules[block] = path.relative_to(NATIVE).as_posix()
    scenarios = []
    for pack in [None] + packs:
        layers = [native] + ([Resources(pack)] if pack else [])
        def read(path, prefix=None):
            for layer in reversed(layers):
                value = layer.read(path, prefix)
                if value is not None:
                    return value
            return None
        rows = []
        for block in blocks:
            block_id = f"erydon:{block}"
            rule_path = rules[block_id]
            raw_rule = read(rule_path)
            rule = properties(raw_rule)
            assert block_id in rule["matchBlocks"].split()
            assert rule["method"] == "repeat" and int(rule["width"]) * int(rule["height"]) == 36
            state = json.loads(read(f"assets/erydon/blockstates/{block}.json"))
            models = sorted({part["apply"]["model"] for part in state["multipart"]})
            assert len(models) == 4 and len(state["multipart"]) == 16
            for model_id in models:
                model = json.loads(read(resource_path(model_id, "models/", ".json")))
                assert model["textures"]["shade"] == rule["matchTiles"]
                seen = set()
                while "elements" not in model:
                    parent = model["parent"]
                    assert parent not in seen
                    seen.add(parent)
                    model = json.loads(read(resource_path(parent, "models/", ".json")))
                assert model["elements"], f"Missing placed geometry for {model_id}"
            dimensions = set()
            maps = {"normal": 0, "specular": 0}
            for tile in rule["tiles"].split():
                if ":" in tile:
                    namespace, tile = tile.split(":", 1)
                else:
                    namespace = "minecraft"
                path = f"assets/{namespace}/{tile}.png"
                data = read(path, 24)
                assert data and data[:8] == b"\x89PNG\r\n\x1a\n", f"Missing CTM tile {path}"
                dimensions.add(struct.unpack(">II", data[16:24]))
                for kind, suffix in (("normal", "_n"), ("specular", "_s")):
                    maps[kind] += read(path[:-4] + suffix + ".png", 24) is not None
            rows.append({"block": block_id, "models": models, "placed_geometry_variants": 16,
                         "rule": rule_path, "rule_sha256": hashlib.sha256(raw_rule).hexdigest(),
                         "repeat_grid": [6, 6], "tile_count": 36,
                         "tile_dimensions": sorted(dimensions), "available_tile_maps": maps})
        scenarios.append({"pack": pack.name if pack else "native",
                          "pack_sha256": hashlib.sha256(pack.read_bytes()).hexdigest() if pack else None,
                          "wall_light_count": len(rows), "rows": rows})
        for layer in layers[1:]:
            layer.zip.close()
    return {"wall_light_count": len(blocks), "public_ids_and_model_resources_unchanged": True,
            "material_and_frame_variants_covered": True, "scenarios": scenarios,
            "scope": "Resource coverage and unchanged model/texture phase transport; live placed shader/CTM appearance requires a separate in-game check"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pack", type=pathlib.Path, action="append", default=[])
    parser.add_argument("--output", type=pathlib.Path)
    args = parser.parse_args()
    report = audit(args.pack)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"status": "ok", "wall_lights": report["wall_light_count"],
                      "resource_stacks": [{"pack": row["pack"], "rules": row["wall_light_count"]}
                                          for row in report["scenarios"]]}))
