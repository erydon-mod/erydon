# Conquest chunk lifecycle smoke

This optional headless GameTest runs ERYDON development classes on Minecraft 1.20.1. Supply your own Fabric Loader 0.17.3 JAR and a mod directory containing Conquest Reforged 1.7.0, Lithium 0.11.4, Daedalon 1.0.9 and Fabric API 0.92.12+1.20.1. The runner writes the input SHA-256s, JVM logs, JUnit XML and a fresh disposable world under the project build directory.

Use the repository's normal development setup, a JDK with both `java` and `javac` available, and enough memory for a 12 GiB server heap. Running the fixture accepts the Minecraft EULA for its disposable server.

From the project root on Windows, run

```powershell
.\gradlew.bat -I tools/validation/conquest_chunk_lifecycle/classpath.gradle exportConquestFixtureClasspath
python tools/validation/conquest_chunk_lifecycle/run.py --mods "<local mod directory>" --loader "<local Fabric Loader 0.17.3 JAR>"
```

The test confirms that Conquest transformed the leaf-collision method. It places a spiral landing, Georgian alcove and cross-border railing, wall light, Daedalon bench, persistent leaves and a two-part shared-cell moulding in two distant chunks. The moulding's eastern stone support belongs to the other chunk.

The fixture saves the world, waits for both chunk-unload callbacks, then reloads the moulding owner while its eastern support is absent. It invokes the carrier's scheduled block-tick handler, checks both paid parts and the queued vanilla retry, then saves and unloads the owner a second time. After restoring the owner, its queued tick and the eastern support, the test checks both paid parts, the other saved states, a remote spiral tread pick and the adjoining wall. The standalone alcove's moulding projects across two horizontal axes. The server collision query must detect the moulding and leave the opening above it clear. After shutdown, the runner independently decodes all eight saved positions from the disk region and checks the carrier's two block-entity parts.

During the guarded save, reload and interaction calls, a test-only hook intercepts synchronous requests from ERYDON or Daedalon for an unavailable FULL chunk. Four active controls cover the loading chunk itself and a separate neighbour, each with both values of the creation flag. The initiating load from the fixture remains permitted, so the guard also observes family code nested inside that load.

The wall-clock limit defaults to 20 minutes and includes cold registry startup. Use `--timeout-minutes` on slower machines. On a timeout the runner attempts a JVM thread dump before stopping its own server.

The result covers this specific dedicated-server layout. The disposable world, logs and report stay in the build directory for diagnosis.
