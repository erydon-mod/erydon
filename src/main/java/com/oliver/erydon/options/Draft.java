package com.oliver.erydon.options;

import net.minecraft.block.BlockState;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import java.util.*;
import java.util.function.*;

/** A local preview. No client-side writes, including on cancel or world changes. */
public final class Draft {
    public final BlockPos pos;
    private final BlockState start;
    private final Function<BlockState, List<Property<?>>> controls;
    private final BiFunction<BlockState, Property<?>, List<BlockState>> choices;
    private final BiFunction<BlockState, Property<?>, String> label;
    private final Predicate<List<BlockState>> submit;
    private final List<BlockState> path = new ArrayList<>();

    // Only Minecraft and JDK types cross the optional mod boundary.
    @SuppressWarnings("unchecked")
    Draft(Map<String, Object> model) {
        pos = (BlockPos) model.get("pos");
        start = (BlockState) model.get("state");
        controls = (Function<BlockState, List<Property<?>>>) model.get("controls");
        choices = (BiFunction<BlockState, Property<?>, List<BlockState>>) model.get("choices");
        label = (BiFunction<BlockState, Property<?>, String>) model.get("label");
        submit = (Predicate<List<BlockState>>) model.get("submit");
    }

    public BlockState state() { return path.isEmpty() ? start : path.get(path.size() - 1); }
    public boolean changed() { return !path.isEmpty(); }
    public List<Property<?>> controls() { return controls.apply(state()); }
    public String value(Property<?> p) {
        String value = label.apply(state(), p);
        return value.matches("[a-z_ ]+|[A-Z_ ]+") ? title(value.replace(' ','_')) : value;
    }
    public boolean apply() { return !changed() || submit.test(List.copyOf(path)); }
    public static String title(String id) {
        StringJoiner words = new StringJoiner(" ");
        for (String word : id.split("_")) {
            if (!word.isEmpty()) words.add(Character.toUpperCase(word.charAt(0)) + word.substring(1).toLowerCase(Locale.ROOT));
        }
        return words.toString();
    }

    public void cycle(Property<?> p, int step) {
        var list = choices.apply(state(), p);
        if (list.isEmpty()) return;
        int i = list.indexOf(state());
        select(list.get(i < 0 ? 0 : Math.floorMod(i + step, list.size())));
    }

    private void select(BlockState next) {
        if (next == start) path.clear();
        else {
            int seen = path.indexOf(next);
            if (seen >= 0) path.subList(seen + 1, path.size()).clear();
            else if (path.size() < Options.MAX_STEPS) path.add(next);
        }
    }

    public void reset() {
        path.clear();
        var defaults = start.getBlock().getDefaultState();
        for (var p : controls()) {
            if (!controls().contains(p)) continue;
            var all = choices.apply(state(), p);
            if (all.isEmpty()) continue;
            if (!defaults.contains(p)) select(all.get(0));
            else all.stream().filter(s -> s.contains(p) && s.get(p).equals(defaults.get(p)))
                    .findFirst().ifPresent(this::select);
        }
    }
}
