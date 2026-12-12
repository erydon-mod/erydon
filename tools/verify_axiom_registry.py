"""Run both mods' editor regression matrix with a locally installed Axiom 1.20.1 jar."""
import argparse
import gzip
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import zipfile
import zlib

import nbtlib as n


ROOT = Path(__file__).resolve().parents[1]
WORLD = "Axiom Catalogue Audit"


def options():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--axiom", required=True, type=Path, help="Installed Axiom jar, e.g. Axiom-6.1.5-for-MC1.20.1.jar")
    parser.add_argument("--daedalon", type=Path, default=ROOT.parent / "daedalon-fabric-mc1.20.1")
    parser.add_argument("--heap", default="21G", help="Client maximum heap (both full block catalogues are loaded)")
    parser.add_argument("--pass", choices=["both","audit","reload","undo"], default="both", dest="passes",
                        help="Use undo for the authored-settings fill/undo fixture alone")
    parser.add_argument("--offline", action="store_true", help="Use already cached Gradle dependencies")
    return parser.parse_args()


def classpath(project, outfile, offline):
    wrapper = project / ("gradlew.bat" if os.name == "nt" else "gradlew")
    commands = [str(wrapper)] if os.name == "nt" else ["bash", str(wrapper)]
    if offline:
        commands.append("--offline")
    commands += ["classes", "configureClientLaunch", "downloadAssets", "exportAxiomRegistryRuntime",
                 "-I", str(ROOT / "tools/axiom_registry_runtime.gradle"), "-PaxiomRuntimeOutput=" + str(outfile)]
    subprocess.run(commands, check=True, cwd=project)
    return json.loads(outfile.read_text(encoding="utf-8"))


def make_world(path):
    if path.exists():
        if str(n.load(path)["Data"]["LevelName"]) != WORLD:
            raise RuntimeError(f"Wrong saved world at {path}")
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    C, I, S, B, L = n.Compound, n.Int, n.String, n.Byte, n.List
    flat = C(layers=L[C]([C(height=I(1),block=S("minecraft:bedrock")),
                         C(height=I(65),block=S("minecraft:stone")),
                         C(height=I(1),block=S("minecraft:smooth_stone"))]),
             biome=S("minecraft:plains"), lakes=B(0), features=B(0), structure_overrides=L[S]([]))
    dims = C({"minecraft:overworld": C(type=S("minecraft:overworld"),
                                      generator=C(type=S("minecraft:flat"),settings=flat))})
    for key, preset, biome in [("the_nether","nether","multi_noise"),("the_end","end","the_end")]:
        source = C(type=S("minecraft:"+biome))
        if key == "the_nether":
            source["preset"] = S("minecraft:nether")
        dims["minecraft:"+key] = C(type=S("minecraft:"+key), generator=C(type=S("minecraft:noise"),
                                    settings=S("minecraft:"+preset),biome_source=source))
    data = C(DataVersion=I(3465),version=I(19133),initialized=B(1),LevelName=S(WORLD),
             Version=C(Id=I(3465),Name=S("1.20.1"),Series=S("main"),Snapshot=B(0)),
             DataPacks=C(Enabled=L[S]([S("vanilla"),S("fabric")]),Disabled=L[S]([S("bundle")])),
             WorldGenSettings=C(seed=n.Long(17),bonus_chest=B(0),generate_features=B(0),dimensions=dims),
             DragonFight=C(NeedsStateScanning=B(1),DragonKilled=B(0),PreviouslyKilled=B(0)),
             GameType=I(1), allowCommands=B(1), SpawnX=I(0), SpawnY=I(5), SpawnZ=I(0))
    n.File({"Data":data},gzipped=True).save(path)


def argsfile(path, values):
    path.write_text("\n".join(json.dumps(str(v).replace("\\","/"),ensure_ascii=False) for v in values)+"\n",
                    encoding="utf-8")


def verify_saved_chunks(game, results):
    """Check original disk palettes before normal load-time orphan repair runs."""
    manifest = results / "saved-states.tsv"
    report = results / "raw-disk-result.txt"
    digest = hashlib.sha256(manifest.read_bytes()).hexdigest()
    if report.is_file() and ("manifest=" + digest) in report.read_text():
        return  # A repeated reload may start from chunks already repaired by the first reopen.
    chunks = {}
    regions = {}
    total = 0
    for line in manifest.read_text().splitlines():
        x, y, z, expected = line.split("\t", 3)
        x, y, z = map(int, (x, y, z))
        cx, cz = x >> 4, z >> 4
        if (cx, cz) not in chunks:
            region = cx >> 5, cz >> 5
            if region not in regions:
                path = game / "saves" / WORLD / "region" / f"r.{region[0]}.{region[1]}.mca"
                regions[region] = path.read_bytes()
            data = regions[region]
            header = ((cx & 31) + (cz & 31) * 32) * 4
            start = int.from_bytes(data[header:header+3], "big") * 4096
            size = int.from_bytes(data[start:start+4], "big")
            encoding = data[start+4]
            payload = data[start+5:start+4+size]
            if encoding == 1:
                payload = gzip.decompress(payload)
            elif encoding == 2:
                payload = zlib.decompress(payload)
            elif encoding != 3:
                raise ValueError(f"Unknown region compression {encoding} at chunk {cx},{cz}")
            sections = n.File.parse(io.BytesIO(payload))["sections"]
            chunks[cx,cz] = {int(s["Y"]):s["block_states"] for s in sections if "block_states" in s}
        states = chunks[cx,cz][y >> 4]
        palette = states["palette"]
        index = 0
        if len(palette) > 1:
            bits = max(4, (len(palette)-1).bit_length())
            per_word = 64 // bits
            cell = (y & 15)*256 + (z & 15)*16 + (x & 15)
            index = (int(states["data"][cell//per_word]) >> (bits*(cell%per_word))) & ((1<<bits)-1)
        state = palette[index]
        actual = "Block{" + str(state["Name"]) + "}"
        if "Properties" in state:
            actual += "[" + ",".join(k+"="+str(v) for k,v in sorted(state["Properties"].items())) + "]"
        if actual != expected:
            raise ValueError(f"Region data at {x},{y},{z}: expected {expected}, read {actual}")
        total += 1
    summary = f"Raw disk PASS states={total} chunks={len(chunks)} manifest={digest}"
    report.write_text(summary+"\n", encoding="utf-8")
    print(summary,flush=True)


def launch_client(java, launch, game, logfile, mode):
    saved = False
    reported_at = None
    tail = ""
    with logfile.open("w",encoding="utf-8") as log:
        process = subprocess.Popen([java,"@"+str(launch)],cwd=game,stdout=log,stderr=subprocess.STDOUT)
        with logfile.open("r",encoding="utf-8",errors="replace") as reader:
            while True:
                try:
                    status = process.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    status = None
                text = tail + reader.read()
                saved |= "ThreadedAnvilChunkStorage: All dimensions are saved" in text
                if reported_at is None and ("AXIOM_REGISTRY_PASS " in text or "AXIOM_REGISTRY_FAIL " in text):
                    reported_at = time.monotonic()
                tail = text[-100:]
                if status is not None:
                    break
                if reported_at is not None and (saved or mode == "reload") and time.monotonic()-reported_at > 60:
                    print(f"The {mode} client reported its result and remained open during shutdown. "
                          f"Closing the disposable client (PID {process.pid}).",flush=True)
                    process.terminate()
                    status = process.wait(timeout=30)
                    break
    text = logfile.read_text(encoding="utf-8",errors="replace")
    if status and (reported_at is None or (mode == "audit" and
            (not saved or not (logfile.parent/"results"/"saved-states.tsv").is_file()))):
        raise subprocess.CalledProcessError(status,[str(java),"@"+str(launch)])
    if status:
        print(f"The {mode} client exited with {status} after reporting its assertions. See {logfile}.",flush=True)
    return text


def main():
    args = options()
    original = args.axiom.resolve(strict=True)
    with zipfile.ZipFile(original) as jar:
        meta = json.loads(jar.read("fabric.mod.json"))
        if meta["id"] != "axiom":
            raise ValueError(f"Expected an Axiom runtime jar, got {meta['id']}")
    version_key = hashlib.sha256(original.read_bytes()).hexdigest()[:12]
    work = ROOT / "build" / "axiom-registry-audit" / version_key
    if args.passes == "undo":
        work /= "undo"
    work.mkdir(parents=True, exist_ok=True)
    er = classpath(ROOT, work / "erydon-runtime.json", args.offline)
    da = classpath(args.daedalon.resolve(strict=True), work / "daedalon-runtime.json", args.offline)
    groups = [os.pathsep.join([*j["classes"], j["resources"]]) for j in (er,da)]
    cp = list(dict.fromkeys([*er["classes"],er["resources"],*da["classes"],da["resources"],
                             *(p for p in er["libs"] if Path(p).exists())]))
    game = work / "game"
    mods = game / "mods"
    mods.mkdir(parents=True,exist_ok=True)
    other_mods = [p for p in mods.glob("*.jar") if p.name != original.name]
    if other_mods:
        raise RuntimeError(f"Unexpected extra mods in disposable audit: {other_mods}")
    installed = mods / original.name
    if not installed.exists():
        shutil.copyfile(original,installed)
    if hashlib.sha256(installed.read_bytes()).hexdigest()[:12] != version_key:
        raise ValueError(f"Wrong Axiom jar at {installed}")
    make_world(game / "saves" / WORLD / "level.dat")
    axiom_config = game / "config" / "axiom" / "axiom.json"
    axiom_config.parent.mkdir(parents=True, exist_ok=True)
    config = json.loads(axiom_config.read_text(encoding="utf-8")) if axiom_config.exists() else {}
    config.setdefault("internal", {})["shownIntroduction"] = True
    axiom_config.write_text(json.dumps(config,indent=2),encoding="utf-8")
    (game / "options.txt").write_text("version:3465\nlang:en_us\nonboardAccessibility:false\n"
        "skipMultiplayerWarning:true\nrenderDistance:4\nsimulationDistance:5\nmaxFps:30\nenableVsync:false\n"
        'mipmapLevels:0\npauseOnLostFocus:false\ngraphicsMode:0\nresourcePacks:["vanilla","fabric"]\n',encoding="utf-8")
    assets = Path(er["gradleHome"]) / "caches/fabric-loom/assets"
    results = work / "results"
    results.mkdir(exist_ok=True)
    kwargs = ["-Dfabric.development=true","-Dfabric.remapClasspathFile="+str(ROOT/".gradle/loom-cache/remapClasspath.txt"),
              "-Dfabric.classPathGroups="+(os.pathsep*2).join(groups)]
    javac = shutil.which("javac")
    if not javac:
        raise RuntimeError("Put a Java 17 JDK on PATH")
    java = Path(javac).resolve().with_name("java.exe" if os.name == "nt" else "java")
    if not java.is_file():
        raise RuntimeError(f"Could not find java beside {javac}")

    def run(mode, files, entries, named):
        classes = work / ("probe-"+mode)
        classes.mkdir(exist_ok=True)
        javac_args = work / (mode+"-javac.args")
        argsfile(javac_args,["--release","17","-proc:none","-classpath",os.pathsep.join([*cp,*map(str,named)]),
                             "-d",classes,*files])
        subprocess.run([javac,"@"+str(javac_args)],check=True)
        (classes/"fabric.mod.json").write_text(json.dumps(dict(schemaVersion=1,id="erydon_axiom_registry_audit",
            version="1.0.0",environment="client",entrypoints=entries)),encoding="utf-8")
        launch = work / (mode+".args")
        argsfile(launch,["-Xms1G","-Xmx"+args.heap,"-XX:ActiveProcessorCount=8",*kwargs,
            "-Derydon.axiomAudit.world="+WORLD,"-Derydon.axiomAudit.output="+str(results),
            "-Derydon.axiomAudit.reload="+str(mode=="reload").lower(),
            "-Derydon.axiomAudit.undoOnly="+str(mode=="undo").lower(),"-classpath",
            os.pathsep.join([*cp,str(classes)]),"net.fabricmc.loader.impl.launch.knot.KnotClient",
            "--gameDir",game,"--assetsDir",assets,"--assetIndex","1.20.1-5","--version","1.20.1",
            "--username","AxiomAudit","--uuid","00000000-0000-0000-0000-000000000012","--accessToken","0",
            "--width","960","--height","600","--quickPlaySingleplayer",WORLD])
        logfile = work / (mode+".log")
        print(f"Starting {mode}, log at {logfile}", flush=True)
        return launch_client(java,launch,game,logfile,mode)

    named_dir = game / ".fabric" / "processedMods"
    if not list(named_dir.glob("axiom-*.jar")):
        src = work / "Remap.java"
        src.write_text("package audit; public class Remap implements net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint {"
                       "public void onPreLaunch(){ System.out.println(\"AXIOM_AUDIT_REMAPPED\"); System.exit(0); }}",encoding="utf-8")
        if "AXIOM_AUDIT_REMAPPED" not in run("remap",[src],{"preLaunch":["audit.Remap"]},[]):
            raise RuntimeError("Fabric did not finish remapping Axiom")
    failed = False
    for mode in (["audit","reload"] if args.passes == "both" else [args.passes]):
        if mode == "audit":
            for report in ["saved-states.tsv","audit-result.txt","audit-failures.tsv","reload-result.txt","reload-failures.tsv","raw-disk-result.txt"]:
                (results/report).unlink(missing_ok=True)
        if mode == "reload" and not (results/"saved-states.tsv").is_file():
            raise RuntimeError("Missing saved manifest. Complete the audit pass first.")
        if mode == "reload":
            verify_saved_chunks(game,results)
        log = run(mode,sorted((ROOT/"src/axiomAudit/java").rglob("*.java")),
                  {"client":["com.oliver.erydon.axiom.AxiomRegistryAudit"]},list(named_dir.glob("*.jar")))
        failed |= "AXIOM_REGISTRY_PASS " not in log or "AXIOM_REGISTRY_SHUTDOWN_ERROR " in log
        print(next((line for line in reversed(log.splitlines()) if "AXIOM_REGISTRY_" in line),
                   f"Missing audit result in {mode}.log"),flush=True)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
