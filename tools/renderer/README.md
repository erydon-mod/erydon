# Offline renderer dependency check

Use JDK 17 and local copies of these original Fabric 1.20.1 artifacts. The probe
reads only the named files and checks the five mod hashes against the pinned
versions in the source.

- `fabric-loader-0.16.10.jar` and `asm-9.7.1.jar` from the Fabric launch classpath
- `fabric-api-0.92.13+1.20.1.jar`
- `sodium-fabric-0.5.13+mc1.20.1.jar`
- `sodium-fabric-0.5.10+mc1.20.1.jar`
- `indium-1.0.36+mc1.20.1.jar`
- `iris-1.7.6+mc1.20.1.jar`

Set `LIB` to a directory containing the files. Run from the repository root.

```sh
java -cp "$LIB/fabric-loader-0.16.10.jar:$LIB/asm-9.7.1.jar" tools/renderer/VerifyRendererResolution.java "$LIB"
```

In PowerShell use the same command with `;` between the two classpath entries.
For the second tested Loader version substitute `fabric-loader-0.20.1.jar` and
`asm-9.10.1.jar` on the classpath.

The check runs Loader discovery and resolution for two distinct temporary host
archives that each declare the same unmodified Indium as a nested jar. It removes
them on exit. No network access, game installation or family build is needed.
A successful run prints twelve cases. Depth 1 means nested, depth 0 means the
separate installation won, and `none` means Indium was excluded. The deliberate
disable case also logs Loader's skip message.

This validates the dependency design. It uses a fixture Minecraft identity
and runs no mixins or client entrypoints. Inspect the final packaged mods
separately and run the in-game rendering and dedicated-server checks.

## Standalone hosts

ERYDON, Themelios, Daedalon, Oikos and Botanikos each work on their own.
Each carries the same bridge declaration and a client entrypoint in its own
package. Loader's object share elects one reporter before the client starts.
The elected copy checks the provider after client initialization. Keep the
translation keys and the set of reported features in sync across hosts.
Lithotheca and Metrakron have no world models that need a bridge.

Run the source parity check with paths to the other Fabric 1.20.1 checkouts.
It needs only Python 3 and does not build any of them.

```sh
python3 tools/renderer/check_family.py ../themelios-fabric-mc1.20.1-and-1.21.1 ../daedalon-fabric-mc1.20.1 ../oikos-fabric-mc1.20.1 ../botanikos-fabric-mc1.20.1
```

When updating the bridge, check the upstream Minecraft and Sodium
constraints, redistribution terms and hash again. Update the verifier and
third-party notices. Keep the original nested JAR intact. Test the package
on plain Fabric, with the matching Sodium alone, with separately installed
Indium, with Iris, with several hosts, and on a dedicated server.
Do not transfer the 1.20.1 pin to a renderer with native API support.
