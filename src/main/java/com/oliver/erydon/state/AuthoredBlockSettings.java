package com.oliver.erydon.state;

import com.oliver.erydon.block.AlcoveBlock;
import com.oliver.erydon.block.AlcoveBlock.AlcoveSpan;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import com.oliver.erydon.block.ColumnBlock;
import com.oliver.erydon.block.DiagonalWallBlock;
import com.oliver.erydon.block.SurroundBlock;
import com.oliver.erydon.block.WindowArchBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.jetbrains.annotations.Nullable;

/** The manual controls external editors may copy. Position and dimension are always supplied by the edit. */
public final class AuthoredBlockSettings {
    private AuthoredBlockSettings() {}

    private enum Family {
        COLUMN(1, ClusterManualLockState.COLUMN_SCOPE, 1, true),
        SURROUND(2, ClusterManualLockState.SURROUND_SCOPE, 1, true),
        WINDOW_ARCH(3, ClusterManualLockState.WINDOW_ARCH_SCOPE, 1, true),
        WINDOW_FRENCH(4, ClusterManualLockState.WINDOW_FRENCH_GEORGIAN_SCOPE, 1, true),
        ARCH(5, ClusterManualLockState.ROMANESQUE_ARCH_SCOPE + "_width", 5, false),
        WALL(6, ClusterManualLockState.GEORGIAN_WALL_SCOPE + "_corner_spacing", 5, false),
        ALCOVE(7, ClusterManualLockState.ALCOVE_SCOPE + "_width", 3, false);

        final int wireId;
        final String scope;
        final int maximum;
        final boolean lock;

        Family(int wireId, String scope, int maximum, boolean lock) {
            this.wireId = wireId;
            this.scope = scope;
            this.maximum = maximum;
            this.lock = lock;
        }
    }

    private static final String ALCOVE_SPAN = ClusterManualLockState.ALCOVE_SCOPE + "_span";

    @FunctionalInterface
    public interface ClientLookup {
        int get(BlockView world, BlockPos pos);
    }

    private static ClientLookup clientLookup = (world, pos) -> 0;

    // Snapshots used by mesh workers are not ClientWorld instances. This separate
    // lookup publishes only the sparse manual window overrides to those workers.
    private static ClientLookup windowLookup = (world, pos) -> 0;

    public static void setWindowLookup(ClientLookup lookup) {
        windowLookup = lookup;
    }

    public static int windowLayout(BlockView world, BlockPos pos) {
        return windowLookup.get(world, pos);
    }

    public static int windowLayout(int packed) {
        if ((packed >>> 8) != Family.WINDOW_FRENCH.wireId || (packed & 1) == 0) return 0;
        int layout = (packed & 255) >>> 1;
        return layout > 0 && layout <= 16 ? layout : 17;
    }

    public static void setClientLookup(ClientLookup lookup) {
        clientLookup = lookup;
    }

    private static @Nullable Family family(Block block) {
        if (block instanceof ColumnBlock) return Family.COLUMN;
        if (block instanceof SurroundBlock) return Family.SURROUND;
        if (block instanceof WindowArchBlock) return Family.WINDOW_ARCH;
        if (block instanceof WindowFrenchGeorgianBlock) return Family.WINDOW_FRENCH;
        if (block instanceof ArchRomanesqueBlock) return Family.ARCH;
        if (block instanceof DiagonalWallBlock) return Family.WALL;
        if (block instanceof AlcoveBlock) return Family.ALCOVE;
        return null;
    }

    public static boolean supports(Block block) {
        return family(block) != null;
    }

    public static boolean sameFamily(Block first, Block second) {
        return family(first) == family(second);
    }

    private static int read(ClusterManualLockState storage, BlockPos pos, Family family) {
        if (family == Family.WINDOW_FRENCH) {
            int layout = storage.georgianLayout(pos);
            // Existing packets use 1 for a lock without geometry.
            return layout == 0 ? 0 : layout > 16 ? 1 : 1 | (layout << 1);
        }
        int value = family.lock ? (storage.isLocked(family.scope, pos) ? 1 : 0)
                : storage.getIntInternal(family.scope, pos);
        int span = family == Family.ALCOVE ? storage.getIntInternal(ALCOVE_SPAN, pos) : 0;
        return value | (span << 4);
    }

    /** Zero is an absent entry. Including the family prevents stale chunk updates applying to another block. */
    public static int packed(ServerWorld world, BlockPos pos) {
        Family family = family(world.getBlockState(pos).getBlock());
        if (family == null) return 0;
        int value = read(ClusterManualLockState.get(world), pos, family);
        return value == 0 ? 0 : (family.wireId << 8) | value;
    }

    public static @Nullable NbtCompound capture(BlockView world, BlockPos pos, BlockState state) {
        Family family = family(state.getBlock());
        if (family == null) return null;
        int value;
        if (world instanceof ServerWorld server) {
            value = read(ClusterManualLockState.get(server), pos, family);
        } else {
            int packed = clientLookup.get(world, pos);
            value = (packed >>> 8) == family.wireId ? packed & 255 : 0;
        }
        NbtCompound tag = new NbtCompound();
        tag.putString("family", family.scope);
        tag.putByte("value", (byte)(value & (family == Family.WINDOW_FRENCH ? 1 : 15)));
        if (family == Family.WINDOW_FRENCH && (value >>> 1) != 0) {
            tag.putByte("layout", (byte)(value >>> 1));
            tag.putString("display_hinge", state.get(WindowFrenchGeorgianBlock.HINGE).asString());
        }
        if (family == Family.ALCOVE && value >>> 4 != 0) {
            tag.putByte("span", (byte)(value >>> 4));
            tag.putByte("display_span", (byte)state.get(AlcoveBlock.SPAN).storedValue());
        }
        return tag;
    }

    /** Null clears the old family's controls on removal. A malformed or mismatched payload changes nothing. */
    public static void apply(ServerWorld world, BlockPos pos, BlockState state, @Nullable NbtCompound tag) {
        Family family = family(state.getBlock());
        if (family == null) return;
        int value = 0;
        int layout = 0;
        AlcoveSpan span = null;
        if (tag != null) {
            if (!family.scope.equals(tag.getString("family")) || !tag.contains("value", NbtElement.BYTE_TYPE)) return;
            value = tag.getByte("value");
            if (value < 0 || value > family.maximum) return;
            if (tag.contains("layout")) {
                if (family != Family.WINDOW_FRENCH || value != 1 || !tag.contains("layout", NbtElement.BYTE_TYPE)) return;
                layout = tag.getByte("layout");
                if (layout < 1 || layout > 16) return;
                String hinge = tag.getString("display_hinge");
                if (!hinge.equals("left") && !hinge.equals("right")) return;
                if (!hinge.equals(state.get(WindowFrenchGeorgianBlock.HINGE).asString())) {
                    layout = WindowFrenchGeorgianBlock.mirroredLayoutCode(layout);
                }
            }
            if (tag.contains("span")) {
                if (family != Family.ALCOVE || !tag.contains("span", NbtElement.BYTE_TYPE)
                        || !tag.contains("display_span", NbtElement.BYTE_TYPE)) return;
                span = AlcoveSpan.fromStoredValue(tag.getByte("span"));
                AlcoveSpan display = AlcoveSpan.fromStoredValue(tag.getByte("display_span"));
                if (span == null || display == null) return;
                AlcoveSpan destination = state.get(AlcoveBlock.SPAN);
                if (display != destination && display.mirrored() == destination) span = span.mirrored();
            }
        }
        if (family.lock) {
            ClusterManualLockState.setLocked(world, family.scope, pos, value != 0);
            if (layout != 0) ClusterManualLockState.setInt(world,
                    ClusterManualLockState.WINDOW_FRENCH_GEORGIAN_LAYOUT_SCOPE, pos, layout);
        } else {
            ClusterManualLockState.setInt(world, family.scope, pos, value);
        }
        if (family == Family.ALCOVE) {
            ClusterManualLockState.setInt(world, ALCOVE_SPAN, pos, span == null ? 0 : span.storedValue());
        }
    }
}
