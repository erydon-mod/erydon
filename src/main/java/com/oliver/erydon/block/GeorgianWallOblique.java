package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;

import java.util.Set;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.loadedState;

/** Horizontal two-by-one runs. Each wall owns the rail up to the halfway baluster. */
public enum GeorgianWallOblique {
    NNE(Direction.NORTH, 1), ESE(Direction.EAST, 1), SSW(Direction.SOUTH, 1), WNW(Direction.WEST, 1),
    NNW(Direction.NORTH, -1), ENE(Direction.EAST, -1), SSE(Direction.SOUTH, -1), WSW(Direction.WEST, -1);

    private static final GeorgianWallOblique[] ARMS = values();
    private static final double HALF_LENGTH = Math.sqrt(5) / 2;
    public final Direction major;
    public final int dx, dz;
    private final int stepX, stepZ;
    private final int hand;

    GeorgianWallOblique(Direction major, int hand) {
        this.major = major;
        this.hand = hand;
        stepX = major.getOffsetX();
        stepZ = major.getOffsetZ();
        dx = 2 * stepX - hand * stepZ;
        dz = 2 * stepZ + hand * stepX;
    }

    static GeorgianWallOblique first(int mask) {
        return ARMS[Integer.numberOfTrailingZeros(mask)];
    }

    static boolean turns(int mask) {
        if (Integer.bitCount(mask) < 2) return false;
        int first = Integer.numberOfTrailingZeros(mask);
        return mask != ((1 << first) | (1 << (first ^ 2)));
    }

    /** Rotation of the north template, before the four ordinary quarter turns. */
    public double angle() {
        return -hand * Math.atan(0.5);
    }

    // Stretch only the long stone courses. Move the full baluster to the quarter point
    // and the outer half-baluster to the seam without stretching either ornament.
    public static double northZ(double z, double centreZ, boolean rail) {
        if (rail) return z < 0.5 ? 0.5 - HALF_LENGTH : 0.375;
        return centreZ < 0.25 ? z + 0.5 - HALF_LENGTH : z - HALF_LENGTH / 2;
    }

    /** Ordinary through walls need no new world reads. A shorter connection
     * occupies its entire quadrant. The two nibbles store opposite hands. */
    static int candidates(int cardinal, int diagonal, boolean post) {
        if (!post && cardinal == 0 && (diagonal == 5 || diagonal == 10)) return 0;
        int blocked = diagonal | cardinal | (cardinal >>> 1) | (cardinal << 3);
        int right = ~blocked & 15;
        int left = ((right << 1) | (right >>> 3)) & 15;
        return right | (left << 4);
    }

    public static int visibleMask(BlockView world, BlockPos pos, BlockState state) {
        return mask(world, pos, candidates(DiagonalWallBlock.cardinalMask(state),
                DiagonalWallBlock.diagonalMask(state), state.get(DiagonalWallBlock.UP)), state);
    }

    static int northFirst(int rails) {
        // GeorgianWallJunction uses Minecraft's south-first numbering. The
        // flat components and candidate masks instead start with north.
        return ((rails & 0x33) << 2) | ((rails & 0xcc) >>> 2);
    }

    static int placementMask(BlockView world, BlockPos pos, int rails, BlockState state) {
        int northFirst = northFirst(rails);
        return mask(world, pos, candidates(northFirst & 15, northFirst >>> 4, true), state);
    }

    // Placement and recalc must ignore old side flags until both ends have been refreshed.
    static int mask(BlockView world, BlockPos pos) {
        return mask(world, pos, loadedState(world, pos));
    }

    static int mask(BlockView world, BlockPos pos, BlockState state) {
        return mask(world, pos, 0xff, state);
    }

    static int mask(BlockView world, BlockPos pos, int candidates, BlockState state) {
        if (candidates == 0) return 0;
        if (world == EmptyBlockView.INSTANCE
                || world instanceof ServerWorld server && !server.getServer().isOnThread()) return 0;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        BlockPos.Mutable probe = new BlockPos.Mutable();
        int result = 0;
        for (int bits = candidates; bits != 0; bits &= bits - 1) {
            GeorgianWallOblique arm = first(bits);
            int tx = x + arm.dx, tz = z + arm.dz;
            if (!GeorgianWallSlopeResolver.isWall(world, probe.set(tx, y, tz), state)) continue;
            // Both ends inspect the same two intervening cells. Neither a nearer
            // rail nor masonry can be bypassed, even if the target is loaded first.
            if (!clear(loadedState(world, probe.set(x + arm.stepX, y, z + arm.stepZ)))
                    || !clear(loadedState(world, probe.set(tx - arm.stepX, y, tz - arm.stepZ)))) continue;
            // Give the short cardinal connections at either end priority. This
            // also prevents crossed links between parallel lines of railing.
            if (GeorgianWallSlopeResolver.isWall(world, probe.set(x, y, z).move(arm.major, 2), state)
                    || GeorgianWallSlopeResolver.isWall(world, probe.set(tx, y, tz).move(arm.major, -2), state)) continue;
            // Keep the new horizontal links off the stair and ramp sections of flights.
            if (inclined(loadedState(world, probe.set(x, y - 1, z)))
                    || inclined(loadedState(world, probe.set(tx, y - 1, tz)))) continue;
            result |= 1 << arm.ordinal();
        }
        return result;
    }

    private static boolean clear(BlockState state) {
        return (state.isAir() && !state.isOf(Blocks.VOID_AIR)) || state.isOf(Blocks.WATER);
    }

    private static boolean inclined(BlockState state) {
        var support = GeorgianWallSupport.of(state);
        return support.shallow() || support == GeorgianWallSupport.STEEP;
    }

    BlockPos target(BlockPos pos) {
        return pos.add(dx, 0, dz);
    }

    static void addNeighbours(BlockView world, BlockPos pos, Set<BlockPos> neighbours) {
        addNeighbours(world, pos, neighbours, loadedState(world, pos));
    }

    static void addNeighbours(BlockView world, BlockPos pos, Set<BlockPos> neighbours, BlockState state) {
        for (int bits = mask(world, pos, state); bits != 0; bits &= bits - 1) {
            neighbours.add(first(bits).target(pos));
        }
    }
}
