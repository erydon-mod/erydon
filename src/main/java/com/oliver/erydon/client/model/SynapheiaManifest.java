package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.client.pom.ErydonCuPomFamilyDiscovery;
import com.oliver.erydon.migration.ErydonIdMigration;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static com.oliver.erydon.client.model.SynapheiaRuleResources.invalid;
import static com.oliver.erydon.client.model.SynapheiaRuleResources.parseTextureIds;

/** Builds Synapheia's immutable rule manifest from the active CTM resource stack. */
final class SynapheiaManifest {
    private static final Set<Direction> ALL_FACES = Set.copyOf(EnumSet.allOf(Direction.class));
    private static final Comparator<Rule> RULE_ORDER = Comparator
            .comparingInt(Rule::priority).reversed()
            .thenComparing((Rule rule) -> rule.matchTiles().isEmpty())
            .thenComparing(rule -> rule.resourceId().getPath());

    private SynapheiaManifest() {
    }

    static Prepared load(ResourceManager manager) {
        return load(manager, Boolean.parseBoolean(System.getProperty("erydon.perf.shared_ctm_prepare", "true")));
    }

    static Prepared load(ResourceManager manager, boolean shareWithPom) {
        var pom = shareWithPom ? new ErydonCuPomFamilyDiscovery.Accumulator() : null;
        var resources = SynapheiaRuleResources.find(manager);
        List<Rule> rules = new ArrayList<>(resources.size());
        Set<String> sourcePacks = new LinkedHashSet<>();
        SynapheiaTileSequencePool tileSequences = new SynapheiaTileSequencePool();
        int bytesRead = 0;
        int legacyTranslucentOverlayRules = 0;
        boolean metricsEnabled = SynapheiaMetrics.enabled();
        for (Map.Entry<Identifier, Resource> entry : resources) {
            Identifier resourceId = entry.getKey();
            Resource resource = entry.getValue();
            byte[] bytes = SynapheiaRuleResources.read(resourceId, resource);
            bytesRead += bytes.length;
            Properties properties = SynapheiaRuleResources.loadProperties(resourceId, bytes);
            Set<Identifier> blocks = parseBlocks(properties.getProperty("matchBlocks"));
            if (blocks.isEmpty()) {
                continue;
            }

            Rule rule = parseRule(resourceId, resource.getResourcePackName(), properties, blocks, tileSequences);
            if (pom != null && rule.method() == Method.REPEAT) {
                pom.acceptRepeat(resourceId, rule.tiles(), rule.repeatSelection(), rule.grout() != null);
            }
            if (rule.method() == Method.OVERLAY_CTM && usesLegacyTranslucentLayer(properties)) {
                legacyTranslucentOverlayRules++;
            }
            rules.add(rule);
            sourcePacks.add(rule.sourcePack());
            if (metricsEnabled) {
                SynapheiaMetrics.event("ctm_rule_parsed", SynapheiaMode.SYNAPHEIA, 0L, fields(
                        "rule_id", rule.id(), "method", rule.method().propertyValue(),
                        "status", "accepted", "block_count", rule.blocks().size()
                ));
            }
        }

        if (rules.isEmpty()) {
            throw new IllegalStateException("No active ERYDON rules under minecraft:" + SynapheiaRuleResources.ROOT + "/.");
        }
        rules.sort(RULE_ORDER);
        long repeatCount = rules.stream().filter(rule -> rule.method() == Method.REPEAT).count();
        long overlayCount = rules.stream().filter(rule -> rule.method() == Method.OVERLAY_CTM).count();
        if (repeatCount == 0) {
            throw new IllegalStateException("The active resource stack contains no ERYDON repeat rules.");
        }
        if (legacyTranslucentOverlayRules > 0) {
            Erydon.LOGGER.info("[{}] Synapheia mapped {} legacy layer=translucent overlay rules to cutout_mipped.",
                    Erydon.MOD_ID, legacyTranslucentOverlayRules);
        }
        if (pom != null) pom.publish(manager);
        return new Prepared(List.copyOf(rules), String.join(", ", sourcePacks), bytesRead,
                Math.toIntExact(repeatCount), Math.toIntExact(overlayCount), 0L);
    }

    static Rule parseRule(Identifier resourceId,
                          String sourcePack,
                          Properties properties,
                          Set<Identifier> blocks) {
        return parseRule(resourceId, sourcePack, properties, blocks, new SynapheiaTileSequencePool());
    }

    private static Rule parseRule(Identifier resourceId, String sourcePack, Properties properties,
                                  Set<Identifier> blocks, SynapheiaTileSequencePool tileSequences) {
        Method method;
        try {
            method = Method.fromProperty(require(properties, "method", resourceId));
        } catch (IllegalStateException exception) {
            throw invalid(resourceId, exception.getMessage());
        }
        int expectedTiles = method == Method.REPEAT ? 36 : 47;
        List<Identifier> tiles = parseTextureIds(require(properties, "tiles", resourceId), resourceId);
        if (tiles.size() != expectedTiles) {
            throw invalid(resourceId, method.propertyValue() + " requires " + expectedTiles
                    + " tiles, found " + tiles.size());
        }

        OverlayLayer overlayLayer = OverlayLayer.CUTOUT_MIPPED;
        SynapheiaRepeatSelection repeatSelection;
        SynapheiaGrout grout = null;
        try {
            repeatSelection = SynapheiaRepeatSelection.fromProperties(properties);
            if (properties.containsKey("synapheiaGrout")) {
                grout = SynapheiaGrout.parse(properties.getProperty("synapheiaGrout"));
            }
        } catch (IllegalArgumentException exception) {
            throw invalid(resourceId, exception.getMessage());
        }
        if (repeatSelection == SynapheiaRepeatSelection.STAGGERED_RANDOM
                && (method != Method.REPEAT || Set.copyOf(tiles).size() != tiles.size())) {
            throw invalid(resourceId, "staggered_random requires a repeat rule with 36 distinct tiles");
        }
        if (grout != null && repeatSelection != SynapheiaRepeatSelection.STAGGERED_RANDOM) {
            throw invalid(resourceId, "synapheiaGrout requires staggered_random repeat selection");
        }
        if (method == Method.REPEAT) {
            int width = parseInt(properties.getProperty("width", "0"), "width", resourceId);
            int height = parseInt(properties.getProperty("height", "0"), "height", resourceId);
            if (width != 6 || height != 6) {
                throw invalid(resourceId, "repeat rules must be 6x6");
            }
        } else {
            String layer = properties.getProperty("layer", "cutout_mipped").trim();
            try {
                overlayLayer = OverlayLayer.fromProperty(layer);
            } catch (IllegalStateException exception) {
                throw invalid(resourceId, exception.getMessage());
            }
        }

        String connect = properties.getProperty("connect", "block").trim();
        if (!"block".equalsIgnoreCase(connect)) {
            throw invalid(resourceId, "only connect=block is supported, found " + connect);
        }
        boolean innerSeams = Boolean.parseBoolean(properties.getProperty("innerSeams", "false").trim());
        Set<Direction> faces = parseFaces(properties.getProperty("faces", "all"), resourceId);
        Set<Identifier> matchTiles = Set.copyOf(parseTextureIds(
                properties.getProperty("matchTiles", ""), resourceId));
        OverlayShape overlayShape = OverlayShape.UNIT_FACE;
        OverlayConnection overlayConnection = OverlayConnection.BLOCK;
        if (method == Method.OVERLAY_CTM) {
            String value = properties.getProperty("SynapheiaOverlayShape",
                    properties.getProperty("synapheiaOverlayShape", "unit_face"));
            try {
                overlayShape = OverlayShape.fromProperty(value);
            } catch (IllegalStateException exception) {
                throw invalid(resourceId, exception.getMessage());
            }
            String connectionValue = properties.getProperty("SynapheiaOverlayConnect",
                    properties.getProperty("synapheiaOverlayConnect", "block"));
            try {
                overlayConnection = OverlayConnection.fromProperty(connectionValue);
            } catch (IllegalStateException exception) {
                throw invalid(resourceId, exception.getMessage());
            }
        }
        int priority = parseInt(properties.getProperty("priority", "0"), "priority", resourceId);

        return new Rule(resourceId, sourcePack, method, tileSequences.intern(tiles), faces,
                blocks, matchTiles, overlayLayer, overlayShape, overlayConnection,
                innerSeams, priority, repeatSelection, grout);
    }

    static Set<Identifier> parseBlocks(String value) {
        return SynapheiaRuleResources.parseBlocks(value);
    }

    private static Set<Direction> parseFaces(String value, Identifier resourceId) {
        EnumSet<Direction> faces = EnumSet.noneOf(Direction.class);
        for (String token : value.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
            switch (token) {
                case "", "\\" -> { }
                case "all" -> faces.addAll(ALL_FACES);
                case "sides" -> faces.addAll(List.of(Direction.NORTH, Direction.SOUTH,
                        Direction.WEST, Direction.EAST));
                case "top", "up" -> faces.add(Direction.UP);
                case "bottom", "down" -> faces.add(Direction.DOWN);
                case "north" -> faces.add(Direction.NORTH);
                case "south" -> faces.add(Direction.SOUTH);
                case "west" -> faces.add(Direction.WEST);
                case "east" -> faces.add(Direction.EAST);
                default -> throw invalid(resourceId, "unsupported face " + token);
            }
        }
        if (faces.isEmpty()) {
            throw invalid(resourceId, "faces must not be empty");
        }
        return Set.copyOf(faces);
    }

    private static boolean usesLegacyTranslucentLayer(Properties properties) {
        return "translucent".equalsIgnoreCase(properties.getProperty("layer", "").trim());
    }

    private static String require(Properties properties, String key, Identifier resourceId) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw invalid(resourceId, "missing " + key);
        }
        return value.trim();
    }

    private static int parseInt(String value, String label, Identifier resourceId) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            throw invalid(resourceId, label + " must be an integer");
        }
    }

    private static Map<String, Object> fields(Object... entries) {
        Map<String, Object> fields = new java.util.LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            fields.put((String) entries[index], entries[index + 1]);
        }
        return fields;
    }

    enum Method {
        REPEAT("repeat"),
        OVERLAY_CTM("overlay_ctm");

        private final String propertyValue;

        Method(String propertyValue) {
            this.propertyValue = propertyValue;
        }

        static Method fromProperty(String value) {
            for (Method method : values()) {
                if (method.propertyValue.equalsIgnoreCase(value.trim())) {
                    return method;
                }
            }
            throw new IllegalStateException("unsupported method " + value);
        }

        String propertyValue() {
            return propertyValue;
        }
    }

    enum OverlayShape {
        UNIT_FACE("unit_face"),
        SOURCE("source");

        private final String propertyValue;

        OverlayShape(String propertyValue) {
            this.propertyValue = propertyValue;
        }

        static OverlayShape fromProperty(String value) {
            for (OverlayShape shape : values()) {
                if (shape.propertyValue.equalsIgnoreCase(value.trim())) {
                    return shape;
                }
            }
            throw new IllegalStateException("unsupported SynapheiaOverlayShape " + value);
        }
    }

    enum OverlayLayer {
        CUTOUT_MIPPED("cutout_mipped"),
        CUTOUT("cutout");

        private final String propertyValue;

        OverlayLayer(String propertyValue) {
            this.propertyValue = propertyValue;
        }

        static OverlayLayer fromProperty(String value) {
            if ("translucent".equalsIgnoreCase(value.trim())) {
                return CUTOUT_MIPPED;
            }
            for (OverlayLayer layer : values()) {
                if (layer.propertyValue.equalsIgnoreCase(value.trim())) {
                    return layer;
                }
            }
            throw new IllegalStateException(
                    "overlay_ctm layer must be cutout or cutout_mipped, found " + value);
        }
    }

    enum OverlayConnection {
        BLOCK("block"),
        RULE("rule");

        private final String propertyValue;

        OverlayConnection(String propertyValue) {
            this.propertyValue = propertyValue;
        }

        static OverlayConnection fromProperty(String value) {
            for (OverlayConnection connection : values()) {
                if (connection.propertyValue.equalsIgnoreCase(value.trim())) {
                    return connection;
                }
            }
            throw new IllegalStateException("unsupported SynapheiaOverlayConnect " + value);
        }
    }

    record Prepared(List<Rule> rules,
                    String sourcePacks,
                    int bytes,
                    int repeatRuleCount,
                    int overlayRuleCount,
                    long durationNanos) {
        Prepared withDuration(long durationNanos) {
            return new Prepared(rules, sourcePacks, bytes, repeatRuleCount, overlayRuleCount, durationNanos);
        }
    }

    record Rule(Identifier resourceId,
                String sourcePack,
                Method method,
                List<Identifier> tiles,
                Set<Direction> faces,
                Set<Identifier> blocks,
                Set<Identifier> matchTiles,
                OverlayLayer overlayLayer,
                OverlayShape overlayShape,
                OverlayConnection overlayConnection,
                boolean innerSeams,
                int priority,
                SynapheiaRepeatSelection repeatSelection,
                SynapheiaGrout grout) {
        Rule {
            LinkedHashSet<Identifier> canonicalBlocks = new LinkedHashSet<>(blocks);
            for (Identifier block : blocks) {
                canonicalBlocks.add(new Identifier(block.getNamespace(),
                        ErydonIdMigration.canonicalPath(block.getPath())));
            }
            blocks = Set.copyOf(canonicalBlocks);
        }

        Rule(Identifier resourceId,
             String sourcePack,
             Method method,
             List<Identifier> tiles,
             Set<Direction> faces,
             Set<Identifier> blocks,
             Set<Identifier> matchTiles,
             boolean innerSeams,
             int priority) {
            this(resourceId, sourcePack, method, tiles, faces, blocks, matchTiles,
                    OverlayLayer.CUTOUT_MIPPED, OverlayShape.UNIT_FACE,
                    OverlayConnection.BLOCK, innerSeams, priority, SynapheiaRepeatSelection.GRID, null);
        }

        Rule(Identifier resourceId,
             String sourcePack,
             Method method,
             List<Identifier> tiles,
             Set<Direction> faces,
             Set<Identifier> blocks,
             Set<Identifier> matchTiles,
             OverlayShape overlayShape,
             boolean innerSeams,
             int priority) {
            this(resourceId, sourcePack, method, tiles, faces, blocks, matchTiles,
                    OverlayLayer.CUTOUT_MIPPED, overlayShape,
                    OverlayConnection.BLOCK, innerSeams, priority, SynapheiaRepeatSelection.GRID, null);
        }

        Rule(Identifier resourceId,
             String sourcePack,
             Method method,
             List<Identifier> tiles,
             Set<Direction> faces,
             Set<Identifier> blocks,
             Set<Identifier> matchTiles,
             OverlayShape overlayShape,
             OverlayConnection overlayConnection,
             boolean innerSeams,
             int priority) {
            this(resourceId, sourcePack, method, tiles, faces, blocks, matchTiles,
                    OverlayLayer.CUTOUT_MIPPED, overlayShape,
                    overlayConnection, innerSeams, priority, SynapheiaRepeatSelection.GRID, null);
        }

        String id() {
            return resourceId + "@" + sourcePack;
        }

        Rule withTiles(List<Identifier> replacementTiles) {
            return new Rule(resourceId, sourcePack, method, replacementTiles, faces,
                    blocks, matchTiles, overlayLayer, overlayShape, overlayConnection,
                    innerSeams, priority, repeatSelection, grout);
        }

        boolean matches(Direction face, Identifier sourceSprite) {
            return face != null && faces.contains(face)
                    && (matchTiles.isEmpty() || matchTiles.contains(sourceSprite));
        }
    }
}
