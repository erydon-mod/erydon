package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.Fluids;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import com.oliver.erydon.util.ClusterRecalcSafety;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded, preflighted edits. Existing construction is never replaced to make a circle fit. */
public final class EktabronPlacement {
    private static final ThreadLocal<Boolean> APPLYING = ThreadLocal.withInitial(() -> false);
    private EktabronPlacement() { }

    public interface Access {
        BlockState state(BlockPos pos);
        boolean loaded(BlockPos pos);
        boolean writable(BlockPos pos);
        boolean set(BlockPos pos, BlockState state);
        int bottomY();
        int topY();
        default boolean clear(BlockPos pos, BlockState state) { return true; }
        default void changed(BlockPos pos, BlockState before, BlockState after) { }
    }

    public enum Status { APPLIED, NO_CHANGE, UNLOADED, NOT_ALLOWED, CONFLICT }
    public record Outcome(Status status, int created, int removed, int changed) {
        public boolean success() { return status == Status.APPLIED || status == Status.NO_CHANGE; }
    }
    public record Change(BlockPos pos, BlockState before, BlockState after) { }
    public record Discovery(Status status, Set<BlockPos> positions) {
        public Discovery { positions = Set.copyOf(positions); }
    }

    public record Plan(Status status, List<Change> changes, int created, int removed) {
        public Plan { changes = List.copyOf(changes); }
        public Outcome apply(Access access) {
            if (status != Status.APPLIED) return new Outcome(status, 0, 0, 0);
            for (Change change : changes) {
                if (!access.loaded(change.pos())) return new Outcome(Status.UNLOADED, 0, 0, 0);
                if (!access.writable(change.pos())) return new Outcome(Status.NOT_ALLOWED, 0, 0, 0);
                if (access.state(change.pos()) != change.before()) return new Outcome(Status.CONFLICT, 0, 0, 0);
                if (change.after().getBlock() instanceof EktabronBlock && !access.clear(change.pos(), change.after())) {
                    return new Outcome(Status.CONFLICT, 0, 0, 0);
                }
            }
            boolean previous = APPLYING.get();
            APPLYING.set(true);
            int applied = 0;
            try {
                for (Change change : changes) {
                    if (!access.set(change.pos(), change.after())) {
                        // Writes are synchronous. Only undo values still owned by this operation.
                        for (int i = applied - 1; i >= 0; i--) {
                            Change old = changes.get(i);
                            if (access.state(old.pos()) == old.after()) access.set(old.pos(), old.before());
                        }
                        return new Outcome(Status.CONFLICT, 0, 0, 0);
                    }
                    applied++;
                }
                for (Change change : changes) access.changed(change.pos(), change.before(), change.after());
                return new Outcome(Status.APPLIED, created, removed, changes.size());
            } finally {
                if (previous) APPLYING.set(true); else APPLYING.remove();
            }
        }
    }

    public static boolean isApplying() { return APPLYING.get(); }

    public static Access access(World world, PlayerEntity player) {
        return new Access() {
            @Override public BlockState state(BlockPos pos) { return world.getBlockState(pos); }
            @Override public boolean loaded(BlockPos pos) {
                return !world.isOutOfHeightLimit(pos) && world.isChunkLoaded(pos);
            }
            @Override public boolean writable(BlockPos pos) {
                return loaded(pos) && world.getWorldBorder().contains(pos)
                        && (player == null || (player.getAbilities().allowModifyWorld && world.canPlayerModifyAt(player, pos)));
            }
            @Override public boolean set(BlockPos pos, BlockState state) {
                return world.setBlockState(pos, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
            @Override public int bottomY() { return world.getBottomY(); }
            @Override public int topY() { return world.getTopY(); }
            @Override public boolean clear(BlockPos pos, BlockState state) {
                return world.canPlace(state, pos, ShapeContext.absent());
            }
            @Override public void changed(BlockPos pos, BlockState before, BlockState after) {
                world.updateNeighbors(pos, before.getBlock());
                if (after.getBlock() != before.getBlock()) world.updateNeighbors(pos, after.getBlock());
                if (after.getFluidState().isOf(Fluids.WATER)) {
                    world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
                }
            }
        };
    }

    public static void registerLayerBreaking() {
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, entity) -> {
            if (!(state.getBlock() instanceof EktabronBlock)) return true;
            return planBreakLayer(access(world, player), pos, state).status() == Status.APPLIED;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (!(state.getBlock() instanceof EktabronBlock block)) return;
            Access access = access(world, player);
            Plan plan = planBreakLayer(access, pos, state);
            if (!plan.apply(access).success()) return;
            var tool = player.getMainHandStack();
            boolean harvest = !player.isCreative() && player.canHarvest(state);
            for (Change change : plan.changes()) {
                BlockPos cell = change.pos();
                block.refresh(world, cell.up());
                block.refresh(world, cell.down());
                if (harvest) Block.dropStacks(change.before(), world, cell, null, player, tool);
            }
        });
    }

    static Plan planBreakLayer(Access access, BlockPos hit, BlockState selected) {
        EktabronBlock block = (EktabronBlock) selected.getBlock();
        EktabronLayout.Part selectedPart = EktabronLayout.part(selected.get(EktabronBlock.PART));
        BlockPos centre = hit.add(-selectedPart.x(), 0, -selectedPart.z());
        List<Change> changes = new ArrayList<>();
        for (EktabronLayout.Part part : EktabronLayout.parts(selectedPart.diameter())) {
            BlockPos cell = centre.add(part.x(), 0, part.z());
            if (!access.loaded(cell)) return empty(Status.UNLOADED);
            BlockState current = access.state(cell);
            if (!owned(current, cell, block, centre, selectedPart.diameter())) continue;
            if (!access.writable(cell)) return empty(Status.NOT_ALLOWED);
            changes.add(new Change(cell, current, current.getFluidState().getBlockState()));
        }
        return new Plan(changes.isEmpty() ? Status.NO_CHANGE : Status.APPLIED, changes, 0, changes.size());
    }

    public static Outcome resize(Access access, BlockPos hit, int diameter) {
        return planResize(access, hit, diameter).apply(access);
    }

    public static Outcome addLayer(Access access, BlockPos hit, Direction direction) {
        return planAddLayer(access, hit, direction).apply(access);
    }

    /** Includes unchanged members so a bulk recalculation visits each stack only once. */
    public static Discovery members(Access access, BlockPos hit) {
        if (!access.loaded(hit)) return new Discovery(Status.UNLOADED, Set.of());
        BlockState selected = access.state(hit);
        if (!(selected.getBlock() instanceof EktabronBlock block)) return new Discovery(Status.NO_CHANGE, Set.of());
        EktabronLayout.Part p = EktabronLayout.part(selected.get(EktabronBlock.PART));
        BlockPos centre = hit.add(-p.x(), 0, -p.z());
        int bottom = hit.getY(), top = bottom;
        Set<BlockPos> members = new LinkedHashSet<>();
        try {
            layer(access, centre, block, p.diameter(), members);
            while (bottom > access.bottomY() && layer(access, centre.withY(bottom - 1), block, p.diameter(), members)) bottom--;
            while (top + 1 < access.topY() && layer(access, centre.withY(top + 1), block, p.diameter(), members)) top++;
            ClusterRecalcSafety.requireLayoutArea((long) (top - bottom + 1) * EktabronLayout.parts(p.diameter()).size());
            // Even an oversized stack reports its already-discovered members. A bulk
            // scan must not rediscover the same rejected stack from every later piece.
            for (BlockPos pos : members) if (!ClusterRecalcSafety.claim(pos)) return new Discovery(Status.NOT_ALLOWED, members);
            return new Discovery(Status.APPLIED, members);
        } catch (Unavailable ignored) { return new Discovery(Status.UNLOADED, members); }
    }

    public static Plan planResize(Access access, BlockPos hit, int diameter) {
        if (diameter < 1 || diameter > 8) throw new IllegalArgumentException("Diameter outside 1–8");
        if (!access.loaded(hit)) return empty(Status.UNLOADED);
        BlockState selected = access.state(hit);
        if (!(selected.getBlock() instanceof EktabronBlock block)) return empty(Status.NO_CHANGE);
        EktabronLayout.Part oldPart = EktabronLayout.part(selected.get(EktabronBlock.PART));
        BlockPos centre = hit.add(-oldPart.x(), 0, -oldPart.z());
        int bottom = hit.getY(), top = bottom;
        try {
            while (bottom > access.bottomY() && layer(access, centre.withY(bottom - 1), block, oldPart.diameter())) bottom--;
            while (top + 1 < access.topY() && layer(access, centre.withY(top + 1), block, oldPart.diameter())) top++;
            return plan(access, block, centre, oldPart.diameter(), diameter, bottom, top, true);
        } catch (Unavailable ignored) { return empty(Status.UNLOADED); }
    }

    /** A picked seed grows its newly placed layer only. Towers above and below keep their footprints. */
    static Plan planSeedDiameter(Access access, BlockPos seed, EktabronBlock block, int diameter) {
        try {
            if (!owned(access.state(seed), seed, block, seed, 1)) return empty(Status.NOT_ALLOWED);
            return plan(access, block, seed, 1, diameter, seed.getY(), seed.getY(), false);
        } catch (Unavailable ignored) {
            return empty(Status.UNLOADED);
        }
    }

    public static Plan planAddLayer(Access access, BlockPos hit, Direction direction) {
        if (direction.getAxis() != Direction.Axis.Y) throw new IllegalArgumentException("Layer direction must be vertical");
        if (!access.loaded(hit)) return empty(Status.UNLOADED);
        BlockState selected = access.state(hit);
        if (!(selected.getBlock() instanceof EktabronBlock block)) return empty(Status.NO_CHANGE);
        EktabronLayout.Part part = EktabronLayout.part(selected.get(EktabronBlock.PART));
        int y = hit.getY() + direction.getOffsetY();
        if (y < access.bottomY() || y >= access.topY()) return empty(Status.NOT_ALLOWED);
        BlockPos centre = hit.add(-part.x(), direction.getOffsetY(), -part.z());
        try { return plan(access, block, centre, part.diameter(), part.diameter(), y, y, false); }
        catch (Unavailable ignored) { return empty(Status.UNLOADED); }
    }

    private static boolean layer(Access access, BlockPos centre, EktabronBlock block, int diameter) {
        return layer(access, centre, block, diameter, null);
    }

    private static boolean layer(Access access, BlockPos centre, EktabronBlock block, int diameter, Set<BlockPos> members) {
        boolean present = false;
        for (EktabronLayout.Part part : EktabronLayout.parts(diameter)) {
            BlockPos pos = centre.add(part.x(), 0, part.z());
            requireLoaded(access, pos);
            if (owned(access.state(pos), pos, block, centre, diameter)) {
                present = true;
                if (members != null) members.add(pos.toImmutable());
            }
        }
        return present;
    }

    private static Plan plan(Access access, EktabronBlock block, BlockPos centre,
                             int oldDiameter, int diameter, int bottom, int top, boolean removeOld) {
        Map<BlockPos, BlockState> updates = new LinkedHashMap<>();
        Set<BlockPos> affected = new LinkedHashSet<>();
        for (int y = bottom; y <= top; y++) {
            BlockPos origin = centre.withY(y);
            Set<BlockPos> candidates = new LinkedHashSet<>();
            if (removeOld) for (EktabronLayout.Part p : EktabronLayout.parts(oldDiameter)) candidates.add(origin.add(p.x(), 0, p.z()));
            for (EktabronLayout.Part p : EktabronLayout.parts(diameter)) candidates.add(origin.add(p.x(), 0, p.z()));
            for (BlockPos pos : candidates) {
                requireLoaded(access, pos);
                BlockState current = access.state(pos);
                boolean ours = owned(current, pos, block, origin, oldDiameter);
                int nextPart = EktabronLayout.partIndex(diameter, pos.getX() - origin.getX(), pos.getZ() - origin.getZ());
                if (nextPart >= 0 && (ours || current.isAir() || current.isOf(Blocks.WATER))) {
                    if (!access.writable(pos)) return empty(Status.NOT_ALLOWED);
                    BlockState next = block.getDefaultState().with(EktabronBlock.PART, nextPart)
                            .with(EktabronBlock.WATERLOGGED, current.getFluidState().isOf(Fluids.WATER));
                    if (!access.clear(pos, next)) {
                        if (ours) return empty(Status.NOT_ALLOWED);
                        continue;
                    }
                    updates.put(pos.toImmutable(), next);
                    affected.add(pos.toImmutable());
                } else if (removeOld && ours && nextPart < 0) {
                    if (!access.writable(pos)) return empty(Status.NOT_ALLOWED);
                    updates.put(pos.toImmutable(), current.getFluidState().getBlockState());
                    affected.add(pos.toImmutable());
                }
            }
        }
        // Include surviving end neighbours; no scan up the tower is needed to settle lips.
        Set<BlockPos> ends = new LinkedHashSet<>(affected);
        for (BlockPos pos : affected) { ends.add(pos.up()); ends.add(pos.down()); }
        for (BlockPos pos : ends) {
            if (pos.getY() < access.bottomY() || pos.getY() >= access.topY()) continue;
            BlockState state = planned(access, updates, pos);
            if (!owned(state, pos, block, centre, diameter)) continue;
            boolean below = EktabronBlock.matchesNeighbour(state, planned(access, updates, pos.down()), Direction.DOWN);
            boolean above = EktabronBlock.matchesNeighbour(state, planned(access, updates, pos.up()), Direction.UP);
            BlockState settled = state.with(EktabronBlock.SECTION, EktabronBlock.Section.of(below, above));
            if (settled != access.state(pos) && !access.writable(pos)) return empty(Status.NOT_ALLOWED);
            updates.put(pos.toImmutable(), settled);
        }
        // Keep an editable target when the entire smaller footprint is obstructed.
        if (removeOld && updates.values().stream().noneMatch(state -> state.isOf(block))) return empty(Status.NO_CHANGE);
        List<Change> changes = new ArrayList<>();
        int created = 0, removed = 0;
        for (var entry : updates.entrySet()) {
            BlockState before = access.state(entry.getKey()), after = entry.getValue();
            if (before == after) continue;
            if (!before.isOf(block) && after.isOf(block)) created++;
            if (before.isOf(block) && !after.isOf(block)) removed++;
            changes.add(new Change(entry.getKey(), before, after));
        }
        return new Plan(changes.isEmpty() ? Status.NO_CHANGE : Status.APPLIED, changes, created, removed);
    }

    private static BlockState planned(Access access, Map<BlockPos, BlockState> updates, BlockPos pos) {
        if (pos.getY() < access.bottomY() || pos.getY() >= access.topY()) return Blocks.AIR.getDefaultState();
        BlockState planned = updates.get(pos);
        if (planned != null) return planned;
        requireLoaded(access, pos);
        return access.state(pos);
    }

    public static boolean owned(BlockState state, BlockPos pos, EktabronBlock block, BlockPos centre, int diameter) {
        if (!state.isOf(block)) return false;
        EktabronLayout.Part part = EktabronLayout.part(state.get(EktabronBlock.PART));
        return part.diameter() == diameter && pos.getX() - part.x() == centre.getX()
                && pos.getZ() - part.z() == centre.getZ();
    }

    private static Plan empty(Status status) { return new Plan(status, List.of(), 0, 0); }
    private static void requireLoaded(Access access, BlockPos pos) {
        if (!access.loaded(pos)) throw Unavailable.INSTANCE;
    }
    private static final class Unavailable extends RuntimeException {
        static final Unavailable INSTANCE = new Unavailable();
        private Unavailable() { super(null, null, false, false); }
    }
}
