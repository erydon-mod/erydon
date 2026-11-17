#!/usr/bin/env python3
"""Compile and run the focused source-only Trim Fabric checks; never packages a JAR.

Reuses the dependency classpath prepared by verifyCopingPlacement. Isolated
class outputs leave shared Gradle outputs untouched during concurrent work.
Run audit_trim_connectivity.py first to regenerate the authored geometry oracle.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classpath-args", type=Path,
                        default=ROOT / "build/coping-placement-probe/launch-classpath.args")
    parser.add_argument("--baseline", "--compiled-baseline", dest="baseline", action="store_true",
                        help="Compile the HEAD helper to demonstrate the regression before the fix")
    args = parser.parse_args()
    if not args.classpath_args.is_file():
        parser.error("Prepare the normal verifyCopingPlacement classpath before this standalone check.")
    output = ROOT / "build/reports/trim-connectivity"
    fixture = output / "stair_geometry.json"
    if not fixture.is_file():
        parser.error("Run python tools/audit_trim_connectivity.py first.")
    mode = "baseline" if args.baseline else "current"
    classes = output / (mode + "-classes")
    classes.mkdir(parents=True, exist_ok=True)
    # This Gradle-generated Java argument file has one quoted/escaped classpath.
    classpath = os.pathsep.join(str(Path(p)) for p in json.loads(
        args.classpath_args.read_text(encoding="utf-8").splitlines()[1]).split(os.pathsep))
    javac = Path(shutil.which("javac") or "javac")
    java = javac.with_name("java.exe" if os.name == "nt" else "java")
    sources = [ROOT / "src/test/java/com/oliver/erydon/client/model/SynapheiaTrimConnectivityLaunchChecks.java"]
    sources.append(ROOT / "src/main/java/com/oliver/erydon/client/model/SynapheiaRepeatBakedModel.java")
    baseline_source = output / "baseline-source/SynapheiaMultifaceConnections.java"
    if args.baseline:
        baseline_source.parent.mkdir(exist_ok=True)
        baseline_source.write_bytes(subprocess.check_output([
            "git", "show", "HEAD:src/main/java/com/oliver/erydon/client/model/SynapheiaMultifaceConnections.java"
        ], cwd=ROOT))
        sources.append(baseline_source)
    else:
        sources.append(ROOT / "src/main/java/com/oliver/erydon/client/model/SynapheiaMultifaceConnections.java")
    compile_args = output / (mode + "-compile.args")
    compile_args.write_text("\n".join(json.dumps(str(arg)) for arg in [
        "--release", "17", "-classpath", classpath, "-d", str(classes), "-proc:none", "-implicit:none", *map(str, sources)
    ]) + "\n", encoding="utf-8")
    try:
        subprocess.run([str(javac), "@" + str(compile_args)], check=True, cwd=ROOT)
    finally:
        if baseline_source.is_file():
            baseline_source.unlink()
            baseline_source.parent.rmdir()
    probe = output / "probe-mod"
    probe.mkdir(exist_ok=True)
    (probe / "fabric.mod.json").write_text(json.dumps({
        "schemaVersion": 1, "id": "erydon_trim_connectivity_probe", "version": "1.0.0",
        "environment": "client", "entrypoints": {"preLaunch": [
            "com.oliver.erydon.client.model.SynapheiaTrimConnectivityLaunchChecks"]}
    }), encoding="utf-8")
    paths = classpath.split(os.pathsep)
    paths = [p for p in paths if "coping-placement-probe" not in p]
    game = next(Path(p) for p in paths if Path(p).name.startswith("minecraft-merged-") and p.endswith(".jar"))
    launch_args = output / (mode + "-launch.args")
    launch_args.write_text("\n".join(json.dumps(str(arg)) for arg in [
        "-Xmx2G", "-Dfabric.development=true", "-Dfabric.gameJarPath=" + str(game),
        "-Dfabric.remapClasspathFile=" + str(ROOT / ".gradle/loom-cache/remapClasspath.txt"),
        "-Derydon.trim.geometry=" + str(fixture), "-classpath",
        os.pathsep.join([str(classes), *paths, str(probe)]),
        "net.fabricmc.loader.impl.launch.knot.KnotClient", "--gameDir", str(output),
        "--version", "1.20.1", "--accessToken", "0"
    ]) + "\n", encoding="utf-8")
    result = subprocess.run([str(java), "@" + str(launch_args)], cwd=output,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
    (output / (mode + "-checks.log")).write_text(result.stdout, encoding="utf-8")
    print("\n".join(line for line in result.stdout.splitlines()
                    if "_OK" in line or "AssertionError" in line or "Exception" in line or "Error:" in line))
    print(f"Exit: {result.returncode}; evidence: {mode}-checks.log")
    raise SystemExit(result.returncode)


if __name__ == "__main__":
    main()
