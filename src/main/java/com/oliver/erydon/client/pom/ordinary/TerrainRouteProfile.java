package com.oliver.erydon.client.pom.ordinary;

import com.mojang.blaze3d.systems.RenderSystem;
import com.oliver.erydon.client.pom.HighPolishShaderAdapter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The measured profile stays automatic. Additional programs require explicit local testing. */
public final class TerrainRouteProfile {
    private static final Logger LOGGER = LoggerFactory.getLogger("erydon/terrain-route");
    // A/B control, read once. Cannot authorize a profile or affect Daedalon.
    private static final boolean DISABLED = Boolean.getBoolean("erydon.disable.ordinaryTerrain");
    static final boolean EXPERIMENTAL = experimentalTerrainEnabled();
    private static final boolean TRACE = Boolean.getBoolean("erydon.debug.ordinaryTerrain");
    private static final String NAME = "ComplementaryUnbound_r5.10_dev6.zip";
    private static final String SHADER_SHA = "7cca32b9c5a2c458b51cad75e68c25f944b04e7933f79ee8c5825b5a7c780a08";
    private static final String OPTIONS_SHA = "f48378607d29ee5f2f116fe8c1a750660ec906a2431744a33e0c3499ca5f45ed";
    private static String lastName;
    private static int lastReload = Integer.MIN_VALUE;
    private static long generation;
    private static boolean enabled;

    private TerrainRouteProfile() {}

    // Read once, before the first program is prepared. Both mods can run alone.
    private static boolean experimentalTerrainEnabled() {
        String override = System.getProperty("erydon.experimental.complementaryTerrain");
        if (override != null) return Boolean.parseBoolean(override);
        var loader = FabricLoader.getInstance();
        return loader.isModLoaded("erydon") && experimentalTerrainEnabled(loader.getConfigDir());
    }

    static boolean experimentalTerrainEnabled(Path configDir) {
        Path file = configDir.resolve("erydon-complementary.properties");
        if (!Files.isRegularFile(file)) return false;
        var settings = new Properties();
        try (var input = Files.newInputStream(file)) {
            settings.load(input);
            return Boolean.parseBoolean(settings.getProperty("experimentalTerrain"));
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Cannot read {}. Using default terrain settings.", file, e);
            return false;
        }
    }

    // ProgramSet is built before we can qualify a pipeline. Keep the exact source
    // for the candidate pack, leaving all renderer, preset and shader hashes intact.
    public static boolean preserveTerrainSource() {
        var config = Iris.getIrisConfig();
        return config == null || preserveTerrainSource(config.getShaderPackName().orElse(""));
    }

    static boolean preserveTerrainSource(String name) {
        return name.isBlank() || NAME.equals(name);
    }

    public static boolean enabled() {
        if (DISABLED || !RenderSystem.isOnRenderThread()) return false;
        var config = Iris.getIrisConfig();
        if (config == null) return false;
        String name = config.getShaderPackName().orElse("");
        int reload = Iris.getPipelineManager().getVersionCounterForSodiumShaderReload();
        if (reload != lastReload || !name.equals(lastName)) {
            lastName = name;
            lastReload = reload;
            generation++;
            enabled = (NAME.equals(name) && qualifies()) || (EXPERIMENTAL && experimentalProfile());
            if (TRACE) LOGGER.info("Ordinary terrain profile: pack={}, generation={}, eligible={}", name, generation, enabled);
        }
        return enabled;
    }

    public static long generation() {
        return generation;
    }

    private static boolean experimentalProfile() {
        if (HighPolishShaderAdapter.profile() != HighPolishShaderAdapter.Profile.COMPLEMENTARY
                || !HighPolishShaderAdapter.labPbrEnabled() || !HighPolishShaderAdapter.ready()) return false;
        var caps = GL.getCapabilities();
        return caps.GL_ARB_separate_shader_objects && caps.GL_ARB_program_interface_query;
    }

    static void fallback(String reason) {
        if (TRACE) LOGGER.info("Using the stock terrain shader ({})", reason);
        else LOGGER.debug("Using the stock terrain shader ({})", reason);
    }

    static void trace(String message) {
        if (TRACE) LOGGER.info("Ordinary terrain: {}", message);
    }

    private static boolean qualifies() {
        try {
            String renderer = GL11.glGetString(GL11.GL_RENDERER);
            String driver = GL11.glGetString(GL11.GL_VERSION);
            var caps = GL.getCapabilities();
            if (renderer == null || !renderer.contains("RTX 5090") || driver == null || !driver.contains("621.14")
                    || !caps.GL_ARB_separate_shader_objects || !caps.GL_ARB_program_interface_query) return false;
            Path directory = Iris.getShaderpacksDirectory();
            try (InputStream stream = Files.newInputStream(directory.resolve(NAME))) {
                var digest = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[8192];
                for (int count; (count = stream.read(buffer)) != -1;) digest.update(buffer, 0, count);
                if (!HexFormat.of().formatHex(digest.digest()).equals(SHADER_SHA)) return false;
            }
            var preset = new Properties();
            try (InputStream stream = Files.newInputStream(directory.resolve(NAME + ".txt"))) {
                preset.load(stream);
            }
            var sorted = new TreeMap<String, String>();
            for (String key : preset.stringPropertyNames()) {
                String value = preset.getProperty(key);
                if (key.indexOf('=') >= 0 || multiline(key) || multiline(value)) return false;
                sorted.put(key, value);
            }
            var normalized = new StringBuilder();
            sorted.forEach((key, value) -> normalized.append(key).append('=').append(value).append('\n'));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.toString().getBytes(StandardCharsets.UTF_8))).equals(OPTIONS_SHA);
        } catch (Exception ex) {
            fallback(ex.toString());
            return false;
        }
    }

    private static boolean multiline(String value) {
        return value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
    }
}
