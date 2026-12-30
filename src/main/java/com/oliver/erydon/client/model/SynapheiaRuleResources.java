package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** One resource contract for terrain, shader discovery and reload diagnostics. */
public final class SynapheiaRuleResources {
    public static final String ROOT = "synapheia/" + Erydon.MOD_ID;
    private static final String SPRITE_ROOT = "optifine/ctm";

    private SynapheiaRuleResources() {}

    public static boolean isRule(Identifier id) {
        return "minecraft".equals(id.getNamespace()) && id.getPath().startsWith(ROOT + "/")
                && id.getPath().endsWith(".properties");
    }

    public static List<Map.Entry<Identifier, Resource>> find(ResourceManager manager) {
        // Minecraft already selected the winning pack for each ID. Only the path varies.
        var entries = new ArrayList<>(manager.findResources(ROOT, SynapheiaRuleResources::isRule).entrySet());
        entries.sort(Map.Entry.comparingByKey(Comparator.comparing(Identifier::getPath)));
        return entries;
    }

    /** Only the rules moved. Relative tiles still refer to the published block atlas. */
    private static String spriteDirectory(Identifier rule) {
        String path = rule.getPath();
        int slash = path.lastIndexOf('/');
        return SPRITE_ROOT + path.substring(ROOT.length(), slash);
    }

    public static byte[] read(Identifier id, Resource resource) {
        try (var input = resource.getInputStream()) {
            return input.readAllBytes();
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read CTM rule " + id + ".", exception);
        }
    }

    public static Properties loadProperties(Identifier id, byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            throw invalid(id, "UTF-8 BOM is not permitted");
        }
        Properties properties = new Properties();
        try (var input = new ByteArrayInputStream(bytes)) {
            properties.load(input);
            return properties;
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to parse CTM rule " + id + ".", exception);
        }
    }

    public static Set<Identifier> parseBlocks(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        Set<Identifier> blocks = new LinkedHashSet<>();
        for (String raw : value.trim().split("\\s+")) {
            String token = raw.trim();
            if (token.isEmpty() || "\\".equals(token) || token.startsWith("!")) {
                continue;
            }
            int stateStart = token.indexOf('[');
            if (stateStart >= 0) {
                token = token.substring(0, stateStart);
            }
            Identifier id = token.indexOf(':') >= 0
                    ? Identifier.tryParse(token)
                    : Identifier.tryParse("minecraft:" + token);
            if (id != null && Erydon.MOD_ID.equals(id.getNamespace())) {
                blocks.add(id);
            }
        }
        return Set.copyOf(blocks);
    }

    public static List<Identifier> parseTextureIds(String value, Identifier resourceId) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<Identifier> result = new ArrayList<>();
        for (String token : value.trim().split("\\s+")) {
            if (token.isEmpty() || "\\".equals(token) || "<skip>".equals(token)) {
                continue;
            }
            int dash = token.indexOf('-');
            if (dash > 0 && token.substring(0, dash).chars().allMatch(Character::isDigit)
                    && token.substring(dash + 1).chars().allMatch(Character::isDigit)) {
                int first = Integer.parseInt(token.substring(0, dash));
                int last = Integer.parseInt(token.substring(dash + 1));
                if (last < first) {
                    throw invalid(resourceId, "descending tile range " + token);
                }
                for (int index = first; index <= last; index++) {
                    result.add(resolveTextureId(Integer.toString(index), resourceId));
                }
            } else {
                result.add(resolveTextureId(token, resourceId));
            }
        }
        return List.copyOf(result);
    }

    private static Identifier resolveTextureId(String token, Identifier resourceId) {
        String namespace = resourceId.getNamespace();
        String path = token.replace('\\', '/');
        int namespaceSeparator = path.indexOf(':');
        if (namespaceSeparator >= 0) {
            namespace = path.substring(0, namespaceSeparator);
            path = path.substring(namespaceSeparator + 1);
        }
        if (path.startsWith("textures/")) {
            path = path.substring("textures/".length());
        } else if (path.startsWith("./")) {
            path = spriteDirectory(resourceId) + "/" + path.substring(2);
        } else if (path.indexOf('/') < 0) {
            path = spriteDirectory(resourceId) + "/" + path;
        }
        if (path.endsWith(".png")) {
            path = path.substring(0, path.length() - 4);
        }
        Identifier id = Identifier.tryParse(namespace + ":" + path);
        if (id == null) {
            throw invalid(resourceId, "invalid texture identifier " + token);
        }
        return id;
    }

    static IllegalStateException invalid(Identifier resourceId, String reason) {
        return new IllegalStateException("Unsupported ERYDON CTM rule " + resourceId + ": " + reason + ".");
    }
}
