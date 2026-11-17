package com.oliver.erydon.client;

import com.oliver.erydon.Erydon;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** Shared client preferences, read only on menu open or connection, never per frame. */
public final class FamilyClientPreferences {
    private static final String NOTICE_KEY = "show_resource_pack_notice";

    private FamilyClientPreferences() { }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("erydon-family-client.properties");
    }

    public static boolean showResourcePackNotice() { return read(path()); }
    public static boolean saveResourcePackNotice(boolean enabled) { return save(path(), enabled); }

    static boolean read(Path path) {
        try {
            return !"false".equalsIgnoreCase(load(path).getProperty(NOTICE_KEY, "true").trim());
        } catch (IOException | IllegalArgumentException exception) {
            Erydon.LOGGER.warn("Could not read shared ERYDON client preferences; pack notices remain enabled.", exception);
            return true;
        }
    }

    static boolean save(Path path, boolean enabled) {
        Path temporary = null;
        try {
            Properties properties = load(path);
            properties.setProperty(NOTICE_KEY, Boolean.toString(enabled));
            Files.createDirectories(path.getParent());
            temporary = Files.createTempFile(path.getParent(), "erydon-family-client.", ".tmp");
            try (var output = Files.newBufferedWriter(temporary)) {
                properties.store(output, "ERYDON family client preferences");
            }
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | IllegalArgumentException exception) {
            Erydon.LOGGER.warn("Could not save shared ERYDON client preferences.", exception);
            return false;
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException ignored) { }
            }
        }
    }

    private static Properties load(Path path) throws IOException {
        Properties properties = new Properties();
        if (Files.exists(path)) {
            try (var input = Files.newBufferedReader(path)) { properties.load(input); }
        }
        return properties;
    }
}
