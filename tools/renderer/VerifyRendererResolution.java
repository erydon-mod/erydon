import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.discovery.ArgumentModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ClasspathModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.discovery.ModDiscoverer;
import net.fabricmc.loader.impl.discovery.ModResolver;
import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.launch.FabricLauncher;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.VersionOverrides;
import net.fabricmc.loader.impl.util.Arguments;

/**
 * Offline Loader discovery and resolution probe. See README.md for inputs.
 * The launcher and game identity are fixtures. No mod entrypoints run.
 */
public final class VerifyRendererResolution {
    private static EnvType side = EnvType.CLIENT;
    private static final Map<Path, String> ids = new HashMap<>();
    private static Path inputs;
    private static Path work;
    private static Path api;

    private static Path checked(String id, String name, String sha256) throws Exception {
        Path file = inputs.resolve(name + ".jar");
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        if (!HexFormat.of().formatHex(hash).equals(sha256)) {
            throw new IllegalArgumentException("Unexpected SHA-256 for " + file);
        }
        ids.put(file, id);
        return file;
    }

    private static Path host(String id, Path indium) throws IOException {
        Path file = work.resolve(id + ".jar");
        String nested = "META-INF/jars/" + indium.getFileName();
        try (var jar = new ZipOutputStream(Files.newOutputStream(file))) {
            jar.putNextEntry(new ZipEntry("fabric.mod.json"));
            jar.write("""
                    {"schemaVersion":1,"id":"%s","version":"1.0.0","depends":{"fabric-api":"*"},
                     "jars":[{"file":"%s"}]}
                    """.formatted(id, nested).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.putNextEntry(new ZipEntry(nested));
            Files.copy(indium, jar);
        }
        ids.put(file, id);
        return file;
    }

    private static <T> T fixture(Class<T> type, Map<String, Object> answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getName().equals("getEnvironmentType")) return side;
            if (!answers.containsKey(method.getName())) throw new UnsupportedOperationException(method.toString());
            return answers.get(method.getName());
        }));
    }

    private static void check(String label, String expected, Path... mods) throws Exception {
        var loader = FabricLoaderImpl.INSTANCE;
        var paths = new ArrayList<String>();
        paths.add(api.toString());
        for (Path file : mods) paths.add(file.toString());
        System.setProperty("fabric.addMods", String.join(File.pathSeparator, paths));

        var scan = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(work));
        scan.addCandidateFinder(new ArgumentModCandidateFinder(false));
        scan.addCandidateFinder(new ClasspathModCandidateFinder());
        var disabled = new HashMap<String, Set<ModCandidateImpl>>();
        var resolved = ModResolver.resolve(scan.discoverMods(loader, disabled), side, disabled);
        var selected = new HashMap<String, ModCandidateImpl>();
        for (var mod : resolved) {
            if (selected.put(mod.getId(), mod) != null) throw new AssertionError("Duplicate " + mod.getId());
        }
        for (Path file : mods) {
            String id = ids.get(file);
            boolean enabled = id.startsWith("host_") || side == EnvType.CLIENT;
            if (selected.containsKey(id) != enabled) throw new AssertionError(label + " unexpected state for " + id);
        }
        if (!Set.of("0.16.10", "0.20.1").contains(selected.get("fabricloader").getVersion().getFriendlyString())) {
            throw new AssertionError("Use Fabric Loader 0.16.10 or 0.20.1");
        }
        if (!selected.containsKey("fabric-api")
                || selected.containsKey("fabric-renderer-indigo") != (side == EnvType.CLIENT)) {
            throw new AssertionError(label + " unexpected Fabric API module selection");
        }
        var indium = selected.get("indium");
        String actual = indium == null ? "none" : indium.getVersion() + " depth=" + indium.getMinNestLevel();
        if (!expected.equals(actual)) throw new AssertionError(label + " expected " + expected + ", got " + actual);
        System.out.println(label + " -> " + actual);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected a local fixture directory");
        System.setProperty("fabric.log.file", "");
        inputs = Path.of(args[0]).toRealPath();
        api = checked("fabric-api", "fabric-api-0.92.13+1.20.1",
                "a3800ddf4f17e659702a3dd3df7cf8422d7362be257bbe56770b530487f682ca");
        Path sodium = checked("sodium", "sodium-fabric-0.5.13+mc1.20.1",
                "688c26029ce69f0b1f7cf936866656ca6723228ac46c4aef5b5f793b1e6abd22");
        Path old = checked("sodium", "sodium-fabric-0.5.10+mc1.20.1",
                "e6ee1af296b48c2dfaac1fa91c9e11e3b0c0bad53934a5e0dee2c1df3aa729ce");
        Path indium = checked("indium", "indium-1.0.36+mc1.20.1",
                "8434d0abc8826e2540c26741fea45a1ab9d48f650746de282b36850fa1d01999");
        Path iris = checked("iris", "iris-1.7.6+mc1.20.1",
                "9eb15e563e0c9ae6eff15b7863f8432dd290cf9f724c7373e9b15b14aa829ed5");
        work = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "fabric-resolution-");
        try {
            FabricLauncherBase.setLauncher(fixture(FabricLauncher.class, Map.of("isDevelopment", false)));
            var mc = new GameProvider.BuiltinMod(List.of(work), new BuiltinModMetadata.Builder("minecraft", "1.20.1").build());
            FabricLoaderImpl.INSTANCE.setGameProvider(fixture(GameProvider.class, Map.of(
                    "getBuiltinMods", List.of(mc), "getLaunchDirectory", work, "getArguments", new Arguments())));
            Path a = host("host_one", indium);
            Path b = host("host_two", indium);
            String nested = "1.0.36+mc1.20.1 depth=1";
            String external = "1.0.36+mc1.20.1 depth=0";
            System.clearProperty("fabric.debug.disableModIds");
            check("Plain Fabric", "none", a, b);
            check("Sodium without a host", "none", sodium);
            check("Standalone A", nested, sodium, a);
            check("Standalone B", nested, sodium, b);
            check("Two hosts", nested, sodium, a, b);
            check("Two hosts with Iris", nested, sodium, a, b, iris);
            check("Separate Indium", external, sodium, a, b, indium);
            check("Separate Indium with Iris", external, sodium, a, b, indium, iris);
            check("Older Sodium", "none", old, a, b);
            System.setProperty("fabric.debug.disableModIds", "indium");
            check("Indium disabled", "none", sodium, a, b);
            System.clearProperty("fabric.debug.disableModIds");
            side = EnvType.SERVER;
            check("Server", "none", a, b);
            check("Server with client mods", "none", a, b, sodium, indium, iris);
        } finally {
            Files.deleteIfExists(work.resolve("host_one.jar"));
            Files.deleteIfExists(work.resolve("host_two.jar"));
            Files.delete(work);
        }
    }
}
