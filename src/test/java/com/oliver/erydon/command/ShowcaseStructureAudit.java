package com.oliver.erydon.command;

import com.google.gson.JsonParser;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Fast checks for the two packaged structures. No server or registry bootstrap required. */
public final class ShowcaseStructureAudit {
    private ShowcaseStructureAudit() {}

    public static void main(String[] args) throws IOException {
        Path directory = Path.of(args[0]);
        for (var style : ErydonBlockTypeShowcase.Style.values()) {
            audit(style, NbtIo.readCompressed(directory.resolve(style.key + ".nbt").toFile()));
        }
    }

    private static void audit(ErydonBlockTypeShowcase.Style style, NbtCompound root) {
        var size = root.getList("size", NbtElement.INT_TYPE);
        require(size.size() == 3 && size.getInt(0) == style.width && size.getInt(1) == style.height
                && size.getInt(2) == style.depth, "Incorrect command footprint " + size);
        require(root.getList("entities", NbtElement.COMPOUND_TYPE).isEmpty(), "Unexpected entities");
        NbtList palette = root.getList("palette", NbtElement.COMPOUND_TYPE);
        NbtList blocks = root.getList("blocks", NbtElement.COMPOUND_TYPE);
        Map<BlockPos, String> cells = new HashMap<>();
        Set<String> labels = new HashSet<>();
        Map<String, Integer> counts = new HashMap<>();
        Set<Integer> states = new HashSet<>();
        for (int i = 0; i < blocks.size(); i++) {
            NbtCompound block = blocks.getCompound(i);
            int state = block.getInt("state");
            require(state >= 0 && state < palette.size(), "Invalid state " + state);
            states.add(state);
            String id = palette.getCompound(state).getString("Name");
            NbtList pos = block.getList("pos", NbtElement.INT_TYPE);
            require(pos.size() == 3, "Invalid position " + pos);
            int x = pos.getInt(0), y = pos.getInt(1), z = pos.getInt(2);
            require(x >= 0 && x < style.width && y >= 0 && y < style.height && z >= 0 && z < style.depth,
                    "Out of bounds " + pos);
            require(cells.put(new BlockPos(x, y, z), id) == null, "Duplicate position " + pos);
            counts.merge(id, 1, Integer::sum);
            if (id.equals("minecraft:dark_oak_sign")) {
                require(y == 1 && palette.getCompound(state).getCompound("Properties").getString("rotation").equals("8"),
                        "Signs must face the entrance at floor level");
                verifySign(block.getCompound("nbt"), style.key, labels);
            } else {
                require(id.startsWith("erydon:") && !block.contains("nbt"), "Unexpected block or entity " + id);
            }
        }
        require(states.size() == palette.size(), "Unused block states");
        boolean georgian = style == ErydonBlockTypeShowcase.Style.GEORGIAN;
        require(cells.size() == (georgian ? 2068 : 2023), "Unexpected number of blocks " + cells.size());
        require(states.size() == (georgian ? 102 : 75), "Unexpected number of states " + states.size());
        var expected = georgian
                ? Set.of("title", "arch", "alcove", "ceiling", "coping", "grand", "cornice", "window", "surround", "wall")
                : Set.of("title", "arch", "alcove", "column", "cornice", "window", "surround");
        require(labels.equals(expected) && labels.size() == style.displays + 1, "Unexpected labels " + labels);
        // Unbroken floor, with a three-block-wide route from the entry stairs to the hearth.
        for (int z = 0; z < style.depth; z++) {
            for (int x = 0; x < style.width; x++) {
                require(cells.containsKey(new BlockPos(x, 0, z)), "Hole in floor");
                if (z < (georgian ? 17 : 22) && Math.abs(x - style.width / 2) < 2) {
                    for (int y = 1; y <= 2; y++) require(!cells.containsKey(new BlockPos(x, y, z)), "Blocked aisle");
                }
            }
        }
        if (georgian) {
            checkCounts(counts, Map.of("arch_georgian", 16, "wall_georgian", 18,
                    "coping_georgian", 7, "coping_georgian_grand", 7, "alcove_georgian", 48,
                    "window_french_georgian", 96, "surround_georgian", 14,
                    "ceiling_coffered_georgian_white_small", 84, "ceiling_coffered_georgian_black_small", 42,
                    "cornice_georgian", 85));
            properties(palette, "alcove_georgian", "span", "single", "left", "right", "triple_left", "triple_center", "triple_right");
            properties(palette, "cornice_georgian", "shape", "straight", "inner_corner", "outer_corner");
            properties(palette, "ceiling_coffered_georgian_white_small", "finish", "matte");
            properties(palette, "ceiling_coffered_georgian_black_small", "finish", "gloss");
        } else {
            checkCounts(counts, Map.of("arch_gothic", 60, "column_gothic", 38, "window_gothic", 145,
                    "surround_gothic_ornate", 14, "alcove_gothic", 30, "cornice_gothic", 41));
            properties(palette, "column_gothic", "part", "plinth", "base", "pillar", "capital");
            properties(palette, "light_pendant", "part", "bottom", "rod", "top");
        }
        properties(palette, "arch_" + style.key, "width", "5");
        properties(palette, "alcove_" + style.key, "part", "base", "middle", "top");
        properties(palette, georgian ? "window_french_georgian" : "window_gothic", "sill_side", "outward");
        System.out.println(style + " verified " + cells.size() + " blocks, " + states.size()
                + " states and " + labels.size() + " signs");
    }

    private static void checkCounts(Map<String, Integer> counts, Map<String, Integer> expected) {
        expected.forEach((form, count) -> {
            int placed = counts.getOrDefault("erydon:glacium_" + form, 0);
            require(placed == count, form + " expected " + count + ", found " + placed);
        });
    }

    private static void properties(NbtList palette, String form, String property, String... values) {
        Set<String> actual = new HashSet<>();
        for (int i = 0; i < palette.size(); i++) {
            NbtCompound state = palette.getCompound(i);
            if (state.getString("Name").endsWith("_" + form)) actual.add(state.getCompound("Properties").getString(property));
        }
        require(actual.equals(Set.of(values)), form + " unexpected " + property + " values " + actual);
    }

    private static void verifySign(NbtCompound sign, String style, Set<String> labels) {
        NbtCompound front = sign.getCompound("front_text");
        require(front.equals(sign.getCompound("back_text")), "Mismatched sign faces");
        var lines = front.getList("messages", NbtElement.STRING_TYPE);
        String prefix = "showcase.erydon.blocktypes." + style + ".";
        String label = null;
        int number = 0;
        for (int i = 0; i < lines.size(); i++) {
            var line = JsonParser.parseString(lines.getString(i));
            var message = line.getAsJsonObject();
            if (message.size() == 1 && message.has("text") && message.get("text").getAsString().isEmpty()) continue;
            require(message.size() == 1 && message.has("translate"), "Sign must use translation keys " + line);
            String key = message.get("translate").getAsString();
            if (label == null) label = key.substring(prefix.length(), key.lastIndexOf('.'));
            require(key.equals(prefix + label + ".line" + ++number), "Incorrect sign key " + key);
        }
        require(number >= 2 && labels.add(label), "Missing or repeated sign " + label);
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
