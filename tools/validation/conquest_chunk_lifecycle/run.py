"""Opt-in Fabric 1.20.1 compatibility smoke with locally supplied binaries."""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

FIXTURE = Path(__file__).resolve().parent
REPO = FIXTURE.parents[2]
MODS = {
    "conquest": "1.7.0",
    "daedalon": "1.0.9",
    "lithium": "0.11.4",
    "fabric-api": "0.92.12+1.20.1",
}


def metadata(path):
    with zipfile.ZipFile(path) as archive:
        if "fabric.mod.json" in archive.namelist():
            return json.loads(archive.read("fabric.mod.json"))
    return {}


def run_java(command, args, cwd, output, name, timeout=None):
    argfile = output / (name + ".args")
    argfile.write_text("\n".join('"' + str(arg).replace("\\", "/").replace('"', '\\"') + '"' for arg in args), encoding="utf-8")
    log = output / (name + ".log")
    with log.open("w", encoding="utf-8") as stream:
        with subprocess.Popen([command, "@" + str(argfile)], cwd=cwd, stdout=stream, stderr=subprocess.STDOUT) as proc:
            try:
                proc.wait(timeout=timeout)
            except subprocess.TimeoutExpired:
                # A blocked server thread cannot advance the in-game test tick limit.
                try:
                    with (output / "timeout-threads.txt").open("w", encoding="utf-8") as dump:
                        subprocess.run(["jcmd", str(proc.pid), "Thread.print", "-l"], stdout=dump,
                                       stderr=subprocess.STDOUT, timeout=15)
                except (OSError, subprocess.TimeoutExpired):
                    pass
                finally:
                    proc.kill()
                    proc.wait()
                raise SystemExit(f"Dedicated server timed out. See {output}")
    if proc.returncode:
        raise SystemExit(f"{name} exited {proc.returncode}. See {log}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mods", type=Path, required=True, help="Directory of locally supplied Fabric mod JARs")
    parser.add_argument("--loader", type=Path, required=True, help="Fabric Loader 0.17.3 JAR")
    parser.add_argument("--classpath", type=Path, default=REPO / "build/conquest-fixture-classpath.txt")
    parser.add_argument("--classes", type=Path, help="Use an isolated current ERYDON class output")
    parser.add_argument("--resources", type=Path, default=REPO / "build/resources/main",
                        help="Use an isolated current ERYDON resource output")
    parser.add_argument("--timeout-minutes", type=int, default=20, help="Wall-clock limit including cold registry startup")
    options = parser.parse_args()
    if options.timeout_minutes < 1:
        parser.error("--timeout-minutes must be positive")
    supplied = {}
    for path in options.mods.glob("*.jar"):
        mod = metadata(path)
        if mod.get("id") in MODS and mod.get("version") == MODS[mod["id"]]:
            supplied[mod["id"]] = path.resolve()
    if set(supplied) != set(MODS):
        raise SystemExit(f"Expected {MODS}, missing {sorted(set(MODS) - supplied.keys())}")
    loader = options.loader.resolve()
    descriptor = metadata(loader)
    if descriptor.get("id") != "fabricloader" or descriptor.get("version") != "0.17.3":
        raise SystemExit("Supply the Fabric Loader 0.17.3 binary")
    original = [Path(line) for line in options.classpath.read_text(encoding="utf-8-sig").splitlines() if line]
    resources = options.resources.resolve()
    production = options.classes.resolve() if options.classes else REPO / "build/classes/java/main"
    remap = REPO / ".gradle/loom-cache/remapClasspath.txt"
    for path in (production, resources / "fabric.mod.json", remap):
        if not path.exists():
            raise SystemExit(f"Run the classpath export first. Missing {path}")
    libraries = []
    for path in original:
        if not path.is_file() or path.suffix != ".jar":
            continue
        if path.name.startswith("fabric-loader-"):
            continue
        mod = metadata(path)
        if mod and mod.get("id") not in {"fabric-gametest-api-v1", "mixinextras", "minecraft"}:
            continue
        libraries.append(path)
    build = REPO / "build"
    work = Path(tempfile.mkdtemp(prefix="conquest-lifecycle-", dir=build))
    print(f"Evidence and disposable world: {work}", flush=True)
    classes, game = work / "fixture-classes", work / "game"
    classes.mkdir()
    mods = game / "mods"
    mods.mkdir(parents=True)
    hashes = {path.name: hashlib.sha256(path.read_bytes()).hexdigest() for path in [*supplied.values(), loader]}
    (work / "inputs.json").write_text(json.dumps(hashes, indent=2), encoding="utf-8")
    compile_cp = os.pathsep.join(map(str, [production, *original]))
    run_java("javac", ["-proc:none", "-g", "--release", "17", "-encoding", "UTF-8", "-cp", compile_cp,
                       "-d", classes, *(FIXTURE / "src").rglob("*.java")], work, work, "compile")
    linked = []
    try:
        for path in supplied.values():
            dest = mods / path.name
            try:
                os.link(path, dest)
            except OSError:
                shutil.copy2(path, dest)
            linked.append(dest)
        (game / "eula.txt").write_text("eula=true\n")
        (game / "server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nview-distance=2\nsimulation-distance=2\n")
        result = work / "result.xml"
        cp = os.pathsep.join(map(str, [classes, FIXTURE / "resources", production, resources, loader, *libraries]))
        run_java("java", ["-Xms512m", "-Xmx12G", "-Djava.awt.headless=true", "-Dfabric.development=true",
                          f"-Dfabric.remapClasspathFile={remap}", "-Dfabric-api.gametest=true",
                          f"-Dfabric-api.gametest.report-file={result}", "-cp", cp,
                          "net.fabricmc.loader.impl.launch.knot.KnotServer", "nogui"], game, work, "server",
                 timeout=options.timeout_minutes * 60)
        suite = ET.parse(result)
        tests = list(suite.iter("testcase"))
        if len(tests) != 1 or not tests[0].get("name", "").endswith(".saveunloadreload") or list(suite.iter("failure")) or list(suite.iter("error")):
            raise SystemExit(f"Expected the single lifecycle GameTest to pass. See {result}")
        run_java("java", ["-Djava.awt.headless=true", "-cp", cp, "smoke.SavedRegion", game / "world/region"],
                 game, work, "disk-readback")
        print(f"Passed {tests[0].get('name')}. See {result} and {work / 'disk-readback.log'}")
    finally:
        for path in linked:
            path.unlink()


if __name__ == "__main__":
    main()
