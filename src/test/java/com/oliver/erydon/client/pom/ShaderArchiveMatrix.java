package com.oliver.erydon.client.pom;

import com.google.common.collect.ImmutableList;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.irisshaders.iris.helpers.StringPair;
import net.irisshaders.iris.shaderpack.include.AbsolutePackPath;
import net.irisshaders.iris.shaderpack.include.IncludeGraph;
import net.irisshaders.iris.shaderpack.include.IncludeProcessor;
import net.irisshaders.iris.shaderpack.option.ShaderPackOptions;
import net.irisshaders.iris.shaderpack.preprocessor.JcppProcessor;
import net.irisshaders.iris.shaderpack.preprocessor.PropertiesPreprocessor;

import java.io.InputStreamReader;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Read-only release checks. Never expands an unidentified ZIP or exports shader text. */
final class ShaderArchiveMatrix {
    private static final Gson JSON = new Gson();
    record Release(String project, String version, String sha512, Map<String, Map<String,String>> cases) {}
    interface Driver {
        List<StringPair> environment();
        List<StringPair> features();
        void compute(String label, String source);
        void link(String label, String program, String vertex, String geometry, String fragment);
    }
    static Map<String, Release> releases() throws Exception {
        try (var stream = ShaderArchiveMatrix.class.getResourceAsStream("/shader-matrix.json")) {
            return JSON.fromJson(new InputStreamReader(Objects.requireNonNull(stream), UTF_8),
                    new TypeToken<Map<String, Release>>() {}.getType());
        }
    }

    static void verify(Path zip, Release release) throws Exception {
        if (release == null || !Files.isRegularFile(zip)) throw new IllegalArgumentException("Missing or unknown input");
        var hash = MessageDigest.getInstance("SHA-512");
        try (var in = Files.newInputStream(zip)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) != -1;) hash.update(buffer, 0, n);
        }
        if (!HexFormat.of().formatHex(hash.digest()).equals(release.sha512()))
            throw new IllegalArgumentException("SHA-512 mismatch for " + release.project());
    }

    private static final Pattern SAMPLES = Pattern.compile("\\b(?:texelFetch|texture)\\w*\\s*\\(");
    private static final Pattern WRITES = Pattern.compile("\\b(?:imageStore|imageAtomic\\w*|atomic\\w*)\\s*\\(");
    private static final Pattern SAMPLERS = Pattern.compile("\\buniform\\s+\\w*sampler\\w*\\s+(\\w+)");
    private static final Pattern OUTPUTS = Pattern.compile("(?:RENDERTARGETS|DRAWBUFFERS):\\s*([0-9, ]+)");
    private static final List<String> PROGRAMS = List.of("gbuffers_terrain", "gbuffers_terrain_solid",
            "gbuffers_terrain_cutout", "gbuffers_water", "shadow", "deferred", "deferred1", "composite", "final");
    private static final List<String> WORLDS = List.of("world0", "world-1", "world1");

    static void run(String id, Path zip, Driver driver) throws Exception {
        Release release = releases().get(id);
        verify(zip, release);
        try (var fs = FileSystems.newFileSystem(zip)) {
            Path root = fs.getPath("/shaders");
            String properties = Files.readString(root.resolve("shaders.properties"));
            // ShaderProperties reads feature lists from the original properties, even when
            // an include guard named SSBO would expand to 1 in the preprocessed copy.
            Properties featureLists = new Properties();
            featureLists.load(new java.io.StringReader(properties));
            var profile = HighPolishShaderAdapter.profileForProperties(properties);
            boolean reference = release.project().startsWith("complementary-");
            var admission = ComplementaryUnboundDev5SourceTransformer.adaptProperties(properties,
                    ComplementaryUnboundDev5SourceTransformer.Mode.AUTO);
            if (reference != (profile == HighPolishShaderAdapter.Profile.COMPLEMENTARY)
                    || reference != admission.eligible() || !reference && !properties.equals(admission.text()))
                throw new AssertionError("Unexpected property admission for " + id);
            ImmutableList<AbsolutePackPath> entries;
            try (var files = Files.walk(root, 2)) {
                entries = files.map(root::relativize).map(Path::toString)
                        .filter(s -> s.matches("(world(0|-1|1)/)?[^/]+\\.(?:[vfgc]sh|tcs|tes)"))
                        .map(s -> AbsolutePackPath.fromAbsolutePath("/" + s)).collect(ImmutableList.toImmutableList());
            }
            var graph = new IncludeGraph(root, entries);
            List<StringPair> environment = driver == null ? List.of() : driver.environment();
            List<StringPair> features = driver == null ? List.of() : driver.features();
            if (entries.isEmpty() || !graph.getFailures().isEmpty())
                throw new IllegalArgumentException("Incomplete includes " + graph.getFailures().keySet());
            List<Throwable> errors = new ArrayList<>();
            for (var preset : release.cases().entrySet()) {
                try {
                    var options = new ShaderPackOptions(graph, preset.getValue());
                    var flags = new TreeMap<String, String>();
                    release.cases().values().forEach(changes -> changes.keySet().forEach(name -> {
                        var set = options.getOptionSet();
                        var values = options.getOptionValues();
                        if (set.isBooleanOption(name)) flags.put(name, String.valueOf(values.getBooleanValueOrDefault(name)));
                        else if (set.getStringOptions().containsKey(name)) flags.put(name, values.getStringValueOrDefault(name));
                    }));
                    if (!flags.entrySet().containsAll(preset.getValue().entrySet()))
                        throw new IllegalArgumentException("Unresolved shader options " + preset + " from " + flags);
                    var includes = new IncludeProcessor(options.getIncludes());
                    // StandardMacros in Iris 1.7.6 always defines both map names. These
                    // are not pack options or a claim that any given sprite has maps.
                    var env = new ArrayList<>(List.of(new StringPair("MC_VERSION","12001"),
                            new StringPair("IS_IRIS","1"), new StringPair("MC_MIPMAP_LEVEL","4"),
                            new StringPair("IRIS_VERSION","10706"), new StringPair("IRIS_TAG_SUPPORT","2"),
                            new StringPair("MC_RENDER_QUALITY","1.0"), new StringPair("MC_SHADOW_QUALITY","1.0"),
                            new StringPair("MC_HAND_DEPTH","0.125"), new StringPair("MC_NORMAL_MAP",""), new StringPair("MC_SPECULAR_MAP","")));
                    env.addAll(environment);
                    var propertyEnv = new ArrayList<>(env);
                    propertyEnv.addAll(features);
                    // ShaderPack makes supported features available to properties first.
                    // GLSL then receives the requested and usable optional feature defines.
                    var active = properties(properties, options, propertyEnv);
                    if (driver != null) {
                        for (String name : names(featureLists, "iris.features.required")) {
                            if (!features.contains(new StringPair("IRIS_FEATURE_" + name, "")))
                                throw new IllegalStateException("Required Iris feature unavailable: " + name);
                        }
                        for (String name : names(featureLists, "iris.features.optional")) {
                            var flag = new StringPair("IRIS_FEATURE_" + name, "");
                            if (features.contains(flag)) env.add(flag);
                        }
                    }
                    var report = new LinkedHashMap<String, Object>();
                    report.put("id", id);
                    report.put("case", preset.getKey());
                    report.put("profile", profile);
                    report.put("hooks", reference ? "native control, see separate CU matrix" : "no CU admission");
                    report.put("flags", flags);
                    report.put("defines", env.stream().map(p -> p.key()+"="+p.value()).toList());
                    report.put("required", featureLists.getProperty("iris.features.required", ""));
                    report.put("optional", featureLists.getProperty("iris.features.optional", ""));
                    report.put("graphFiles", graph.getNodes().size());
                    report.put("capabilityCheck", driver == null ? "unverified" : "Iris + GL");
                    report.put("bindings", active.stringPropertyNames().stream().filter(key ->
                            key.startsWith("image.") || key.startsWith("bufferObject.") || key.startsWith("customTexture."))
                            .sorted().toList());
                    report.put("maps", mappings(root, options, propertyEnv));
                    report.put("computeEntries", entries.stream().map(AbsolutePackPath::getPathString)
                            .filter(s -> s.endsWith(".csh")).sorted().toList());
                    var programs = new LinkedHashMap<String, Object>();
                    report.put("programs", programs);
                    for (String world : WORLDS) {
                        String prefix = "/" + world + "/";
                        if (!Files.isRegularFile(root.resolve(world + "/gbuffers_terrain.fsh"))) prefix = "/";
                        var selected = new ArrayList<>(PROGRAMS);
                        if (release.project().equals("photon-shader")) selected.add("deferred4");
                        if (release.project().equals("bliss-shader")) selected.add("composite1");
                        for (String program : selected) {
                            String path = prefix + program;
                            String label = world + "/" + program;
                            if (!graph.getNodes().containsKey(AbsolutePackPath.fromAbsolutePath(path + ".fsh"))) {
                                if (program.equals("gbuffers_terrain") || program.equals("gbuffers_water"))
                                    throw new IllegalArgumentException("Missing " + label);
                                continue;
                            }
                            var data = new LinkedHashMap<String,Object>();
                            programs.put(label, data);
                            data.put("path", path);
                            String vertex = source(includes, path + ".vsh", env);
                            String fragment = source(includes, path + ".fsh", env);
                            String geometry = Files.exists(root.resolve(path.substring(1)+".gsh"))
                                    ? source(includes, path + ".gsh", env) : null;
                            data.put("geometry", geometry != null);
                            data.put("condition", active.getProperty("program." + path.substring(1) + ".enabled","default"));
                            String combined = vertex + "\n" + Objects.toString(geometry, "") + "\n" + fragment;
                            data.put("sha256", ComplementaryUnboundDev5SourceTransformer.sha256(combined));
                            data.put("samplers", SAMPLERS.matcher(combined).results().map(m -> m.group(1)).distinct().sorted().toList());
                            data.put("targets", OUTPUTS.matcher(fragment).results().map(m -> m.group(1).strip()).toList());
                            data.put("sampleSites", SAMPLES.matcher(fragment).results().count());
                            data.put("writeSites", WRITES.matcher(combined).results().count());
                            if (!reference) {
                                var gate = ComplementaryUnboundDev5SourceTransformer.transformProgram(program, vertex, fragment,
                                        "", "", admission.eligible());
                                if (gate.changed() || gate.vertexText() != vertex || gate.fragmentText() != fragment)
                                    throw new AssertionError("Native program changed " + label);
                            }
                            if (driver != null && (world.equals("world0") && (program.startsWith("gbuffers_")
                                    || program.equals("shadow") || preset.getKey().equals("native") || preset.getKey().equals("lab"))
                                    || program.equals("gbuffers_terrain"))) {
                                try {
                                    driver.link(id + "/" + preset.getKey() + "/" + label, program, vertex, geometry, fragment);
                                    data.put("link", "pass");
                                } catch (RuntimeException | AssertionError failure) {
                                    data.put("link", "fail");
                                    String message = Objects.toString(failure.getMessage(), "");
                                    data.put("reason", message.contains(" link: ") ? "link failure"
                                            : message.contains(" compile: ") ? "compile failure" : failure.getClass().getSimpleName());
                                    System.err.println("ERYDON_SHADER_LINK_FAILED " + id + " " + preset.getKey()
                                            + " " + label + " " + message.lines().findFirst().orElse(""));
                                    errors.add(failure);
                                }
                            }
                        }
                    }
                    if (driver != null && id.equals("cpD4esk9")) {
                        // Shadow lighting and deferred reflection each have a separate compute path.
                        for (String world : WORLDS) {
                            for (String shader : List.of("shadowcomp.csh", "deferred1.csh")) {
                                String path = world + "/" + shader;
                                String code = source(includes, "/" + path, env);
                                var data = new LinkedHashMap<String,Object>();
                                programs.put(path, data);
                                data.put("path", "/" + path);
                                data.put("compute", true);
                                data.put("sha256", ComplementaryUnboundDev5SourceTransformer.sha256(code));
                                data.put("writeSites", WRITES.matcher(code).results().count());
                                try {
                                    driver.compute(id + "/" + preset.getKey() + "/" + path, code);
                                    data.put("link", "pass");
                                } catch (RuntimeException | AssertionError failure) {
                                    data.put("link", "fail");
                                    System.err.println("ERYDON_SHADER_LINK_FAILED " + id + " " + preset.getKey()
                                            + " " + path + " " + failure);
                                    errors.add(failure);
                                }
                            }
                        }
                    }
                    System.out.println("ERYDON_SHADER_CASE " + JSON.toJson(report));
                } catch (Exception | AssertionError failure) {
                    errors.add(failure);
                    System.err.println("ERYDON_SHADER_INCOMPLETE " + id + " " + preset.getKey() + " " + failure);
                }
            }
            if (!errors.isEmpty()) {
                var failure = new AssertionError("INCOMPLETE " + id + " failures=" + errors.size());
                errors.forEach(failure::addSuppressed);
                throw failure;
            }
            System.out.println("ERYDON_SHADER_COMPLETE " + id + " cases=" + release.cases().size());
        }
    }

    private static Properties properties(String text, ShaderPackOptions options, List<StringPair> env)
            throws java.io.IOException {
        Properties active = new Properties();
        active.load(new java.io.StringReader(PropertiesPreprocessor.preprocessSource(text, options, env)));
        return active;
    }

    private static List<String> names(Properties properties, String key) {
        return Arrays.stream(properties.getProperty(key, "").strip().split("\\s+")).filter(s -> !s.isEmpty()).toList();
    }

    private static Map<String,Object> mappings(Path root, ShaderPackOptions options, List<StringPair> env)
            throws java.io.IOException {
        var result = new LinkedHashMap<String,Object>();
        for (String type : List.of("block", "item", "entity")) {
            Path file = root.resolve(type + ".properties");
            if (!Files.isRegularFile(file)) {
                result.put(type, "absent");
                continue;
            }
            var map = properties(Files.readString(file, java.nio.charset.StandardCharsets.ISO_8859_1), options, env);
            var ids = new TreeSet<String>();
            var tagged = new TreeSet<String>();
            var water = new TreeSet<String>();
            var family = new TreeSet<String>();
            for (String key : map.stringPropertyNames()) {
                if (!key.matches(type + "\\.\\d+")) continue;
                int id = Integer.parseInt(key.substring(type.length()+1));
                if (HighPolishShaderAdapter.isReservedMaterial(id) || id == 12067 || id == 20500 || id == 32001)
                    ids.add(key);
                for (String name : names(map, key)) {
                    if (name.startsWith("%") || name.startsWith("#")) tagged.add(key);
                    if (name.matches("(?:minecraft:)?(?:water|water_cauldron)(?::.*)?")) water.add(key + " " + name);
                    if (name.matches("(?:erydon|themelios|daedalon|oikos|botanikos):.*")) family.add(key);
                }
            }
            result.put(type, Map.of("properties", map.size(), "tagKeys", tagged, "water", water,
                    "selectedIdUses", ids, "explicitFamilyKeys", family));
        }
        return result;
    }

    private static String source(IncludeProcessor includes, String path, List<StringPair> env) {
        var lines = includes.getIncludedFile(AbsolutePackPath.fromAbsolutePath(path));
        String source = JcppProcessor.glslPreprocessSource(String.join("\n", lines) + "\n", env);
        if (!source.contains("main(") && !source.contains("main (")) throw new IllegalArgumentException("No main in " + path);
        return source;
    }
}
