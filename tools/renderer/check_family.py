"""Compare standalone 1.20.1 renderer support across specified checkouts."""
import json
import sys
from pathlib import Path

REFERENCE = Path(__file__).resolve().parents[2]
PACKAGES = {"erydon": "erydon", "themelios": "erydonthemelios", "daedalon": "daedalon",
            "oikos": "oikos", "botanikos": "botanikos"}


def check(root):
    resources = root / "src/main/resources"
    manifest = json.loads((resources / "fabric.mod.json").read_text(encoding="utf-8"))
    mod = manifest["id"]
    namespace = PACKAGES[mod]
    client = f"com.oliver.{namespace}.client.RendererNotice"
    if "minecraft_version=1.20.1" not in (root / "gradle.properties").read_text().splitlines():
        raise ValueError(f"{mod}: wrong Minecraft target")
    if manifest["entrypoints"]["client"].count(client) != 1 or client in manifest["entrypoints"]["main"]:
        raise ValueError(f"{mod}: check the client entrypoint")
    for kind in ("depends", "recommends"):
        if {"sodium", "indium", "iris"}.intersection(manifest.get(kind, {})):
            raise ValueError(f"{mod}: optional client mod in {kind}")
    if "apply from: 'gradle/renderer.gradle'" not in (root / "build.gradle").read_text(encoding="utf-8"):
        raise ValueError(f"{mod}: missing bridge configuration")
    shared = [Path("gradle/renderer.gradle"), Path("src/main/java/com/oliver/erydon/client/RendererNotice.java")]
    lang = Path("src/main/resources/assets/erydon_renderer/lang")
    shared += [lang / filename.name for filename in (REFERENCE / lang).glob("*.json")]
    keys = set(json.loads((REFERENCE / lang / "en_us.json").read_text(encoding="utf-8")))
    for path in shared:
        data = (REFERENCE / path).read_text(encoding="utf-8")
        if path.suffix == ".java":
            data = data.replace("package com.oliver.erydon.", f"package com.oliver.{namespace}.")
            path = Path(path.as_posix().replace("/erydon/", f"/{namespace}/"))
        elif path.suffix == ".json" and set(json.loads(data)) != keys:
            raise ValueError(f"Translation keys differ in {path}")
        if (root / path).read_text(encoding="utf-8") != data:
            raise ValueError(f"{mod}: renderer support differs at {path}")
    print(f"{mod}: client-only notice, bridge configuration and translations match")


if __name__ == "__main__":
    check(REFERENCE)
    for directory in sys.argv[1:]:
        check(Path(directory))
