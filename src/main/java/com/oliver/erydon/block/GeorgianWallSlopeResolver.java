package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.StairShape;
import net.minecraft.block.enums.WallShape;
import net.minecraft.state.property.Properties;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Detects the support patterns used by Georgian walls on 1:2 and 1:1 stairs.
 * No extra persisted blockstate is needed: the render choice is derived from
 * the live run.
 */
public final class GeorgianWallSlopeResolver {
    private static final double EPSILON = 0.0001D;

    private GeorgianWallSlopeResolver() {
    }

    public static Mode resolve(BlockView world, BlockState state, BlockPos pos) {
        return resolve(world, state, pos, -1);
    }

    static Mode resolve(BlockView world, BlockState state, BlockPos pos, int railConnections) {
        if (!(state.getBlock() instanceof DiagonalWallBlock)) {
            return Mode.NONE;
        }
        // Starlight asks for outline shapes from chunk-lighting workers. The
        // resolver intentionally calls neighbouring blocks' shape methods, and
        // those methods (including third-party mixins) may synchronously query
        // the world. Keep accurate interaction shapes on the client and server
        // thread, but make background lighting use DiagonalWallBlock's cached
        // flat shape without entering any world-derived resolver path.
        if (world instanceof ServerWorld serverWorld
                && !serverWorld.getServer().isOnThread()) {
            return Mode.NONE;
        }

        Part supportPart = partForSupport(world, pos.down());
        SlopeCandidate candidate = findSlopeCandidate(world, pos, supportPart);
        if (candidate != null && candidate.flights() != 0) {
            return new Mode(Part.NONE, Direction.NORTH, Profile.NONE, Variant.REGULAR, candidate.flights());
        }
        if (candidate != null && candidate.descendingLanding()) {
            return new Mode(Part.LOWER, candidate.uphill(), Profile.STEEP_45, Variant.OFFRAMP);
        }
        if (candidate == null || candidate.profile() == Profile.NONE) {
            return Mode.NONE;
        }
        if (candidate.profile() == Profile.STEEP_45) {
            supportPart = Part.LOWER;
        } else if (supportPart == Part.NONE) {
            return Mode.NONE;
        }

        // A lower 27-degree piece which has only an upper piece behind it is
        // the first flat wall at the top, not another incline piece. This is
        // what guarantees that a shallow run finishes on its upper model.
        if (isShallowFlatContinuation(world, pos, supportPart, candidate)) {
            return Mode.NONE;
        }

        boolean continuesUphill = hasSlopeNeighbour(world, pos, supportPart, candidate, true);
        boolean continuesDownhill = hasSlopeNeighbour(world, pos, supportPart, candidate, false);
        boolean flatBelow = false;
        boolean flatAbove = false;
        if (candidate.profile() == Profile.STEEP_45) {
            int rails = railConnections < 0 ? GeorgianWallJunction.railConnections(world, pos) : railConnections;
            int axial = GeorgianWallJunction.bit(candidate.uphill()) | GeorgianWallJunction.bit(candidate.uphill().getOpposite());
            boolean hasFlatCorner = (rails & ~axial) != 0;
            flatAbove = !continuesUphill && isWall(world, pos.offset(candidate.uphill()));
            flatBelow = !continuesDownhill && isWall(world, pos.offset(candidate.uphill().getOpposite()).down());
            flatBelow |= isLowCornerBoundary(hasFlatCorner, continuesUphill, continuesDownhill);
            flatAbove |= isHighCornerBoundary(hasFlatCorner, continuesUphill, continuesDownhill);
        } else if (supportPart == Part.UPPER && continuesUphill) {
            // The next full-height section is a level landing unless a raised
            // half-height section follows it. Keep reads inside chunk meshers'
            // two-block boundary, even when that landing branches again.
            flatAbove = !isShallowRunWall(world, pos.offset(candidate.uphill(), 2).up(), Part.UPPER,
                    candidate.uphill());
        }
        flatBelow |= isLowShallowTermination(
                candidate.profile(),
                continuesUphill,
                continuesDownhill
        );
        flatAbove |= isHighShallowTermination(
                candidate.profile(),
                continuesUphill,
                continuesDownhill
        );
        boolean steepOnrampAnchor = candidate.profile() == Profile.STEEP_45
                && !isAlignedBottomStair(loadedState(world, pos.down()), candidate.uphill());

        Variant variant = transitionVariant(
                supportPart,
                candidate.profile(),
                flatBelow,
                flatAbove,
                steepOnrampAnchor
        );
        return modeForSlope(supportPart, candidate.uphill(), candidate.profile(), variant);
    }

    static Mode modeForSlope(Part supportPart,
                             Direction uphill,
                             Profile profile,
                             Variant variant) {
        if (supportPart == Part.NONE
                || uphill == null
                || profile == null
                || profile == Profile.NONE
                || variant == null) {
            return Mode.NONE;
        }

        if (profile == Profile.SHALLOW_27) {
            if (variant == Variant.ONRAMP && supportPart != Part.LOWER) {
                return Mode.NONE;
            }
            if (variant == Variant.OFFRAMP && supportPart != Part.UPPER) {
                return Mode.NONE;
            }
        } else if (supportPart != Part.LOWER) {
            return Mode.NONE;
        }

        return new Mode(supportPart, uphill, profile, variant);
    }

    public static Part partForSupport(BlockView world, BlockPos supportPos) {
        BlockState support = loadedState(world, supportPos);
        return partForSupport(world, supportPos, support);
    }

    private static Part partForSupport(BlockView world, BlockPos supportPos, BlockState support) {
        // A Georgian wall is never a stair support. Avoid recursively asking a
        // stacked wall for its own world-derived interaction shape.
        if (support.getBlock() instanceof DiagonalWallBlock) {
            return Part.NONE;
        }
        if (support.getBlock() instanceof ShallowStairsBlockBase shallowStair) {
            StairShape shape = support.contains(Properties.STAIR_SHAPE)
                    ? support.get(Properties.STAIR_SHAPE)
                    : null;
            return partForShallowStair(shallowStair.isTopHalf(), shape);
        }

        if (support.getBlock() instanceof SlabBlock && support.contains(Properties.SLAB_TYPE)) {
            return partForSlab(support.get(Properties.SLAB_TYPE));
        }

        if (support.getBlock() instanceof LayerBlock
                && support.contains(LayerBlock.LAYERS)
                && support.contains(LayerBlock.TOP)) {
            return partForLayer(
                    support.get(LayerBlock.LAYERS),
                    support.get(LayerBlock.TOP)
            );
        }

        if (support.getBlock() instanceof LayerMultifaceBlock) {
            return partForMultifaceLayer(
                    support.get(LayerMultifaceBlock.LAYERS),
                    support.get(LayerMultifaceBlock.NORTH),
                    support.get(LayerMultifaceBlock.SOUTH),
                    support.get(LayerMultifaceBlock.EAST),
                    support.get(LayerMultifaceBlock.WEST),
                    support.get(LayerMultifaceBlock.UP),
                    support.get(LayerMultifaceBlock.DOWN)
            );
        }

        // loadedState uses void air when the chunk is not immediately
        // available. Do not pass that fallback into third-party shape hooks,
        // which may query the ServerWorld again and defeat the non-blocking
        // lookup above.
        if (support.isAir()) {
            return Part.NONE;
        }

        VoxelShape outline = support.getOutlineShape(world, supportPos, ShapeContext.absent());
        if (isLowerHalfLayer(outline)) {
            return Part.UPPER;
        }

        VoxelShape collision = support.getCollisionShape(world, supportPos, ShapeContext.absent());
        return Block.isShapeFullCube(collision) ? Part.LOWER : Part.NONE;
    }

    private static SlopeCandidate findSlopeCandidate(BlockView world, BlockPos pos, Part part) {
        BlockState support = loadedState(world, pos.down());
        // A slab at a landing can see several full-height side walls at its
        // own Y. The wall one level away identifies the genuine flight.
        SlopeCandidate gradeChange = null;
        SlopeCandidate level = null;
        boolean sawShallowGrade = false;
        boolean fullLanding = part == Part.LOWER && !(support.getBlock() instanceof StairsBlock);
        boolean hasDescendingStair = false;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            if (part != Part.NONE && supportsShallowDirection(support, direction)) {
                boolean lower = part == Part.LOWER;
                Part other = lower ? Part.UPPER : Part.LOWER;
                BlockPos gradedNeighbour = lower
                        ? pos.offset(direction).up()
                        : pos.offset(direction.getOpposite()).down();
                if (isShallowRunWall(world, gradedNeighbour, other, direction)) {
                    sawShallowGrade = true;
                    BlockPos foot = lower ? pos : gradedNeighbour;
                    BlockPos head = lower ? gradedNeighbour : pos;
                    if (isPreferredShallowGrade(world, foot, head, direction)) {
                        if (gradeChange != null) {
                            return sharedLanding(world, pos, support, part);
                        }
                        gradeChange = new SlopeCandidate(Profile.SHALLOW_27, direction);
                    }
                } else if (gradeChange == null && level != SlopeCandidate.AMBIGUOUS
                        && !(support.getBlock() instanceof ShallowStairsBlockBase
                        && support.get(Properties.STAIR_SHAPE) != StairShape.STRAIGHT)
                        && isShallowRunWall(world, pos.offset(lower ? direction.getOpposite() : direction),
                                other, direction)) {
                    level = level == null ? new SlopeCandidate(Profile.SHALLOW_27, direction)
                            : SlopeCandidate.AMBIGUOUS;
                }
            }
            if (hasSteepSlopeNeighbour(world, pos, support, part, direction)) {
                if (gradeChange != null) {
                    return sharedLanding(world, pos, support, part);
                }
                gradeChange = new SlopeCandidate(Profile.STEEP_45, direction);
            }
            if (fullLanding && !hasDescendingStair) {
                hasDescendingStair = steepStairWall(world, pos.offset(direction).down(), direction.getOpposite());
            }
        }
        if (hasDescendingStair) {
            return sharedLanding(world, pos, support, part);
        }
        if (gradeChange != null) {
            return gradeChange;
        }
        return sawShallowGrade ? SlopeCandidate.AMBIGUOUS : level;
    }

    private static SlopeCandidate sharedLanding(BlockView world, BlockPos pos, BlockState support, Part part) {
        int packed = 0;
        int count = 0;
        Flight single = Flight.NONE;
        Direction singleSide = Direction.NORTH;
        for (Direction outward : Direction.Type.HORIZONTAL) {
            Flight rising = landingArm(world, pos, support, part, outward, true);
            Flight falling = landingArm(world, pos, support, part, outward, false);
            if (rising != Flight.NONE && falling != Flight.NONE) return SlopeCandidate.AMBIGUOUS;
            Flight flight = rising != Flight.NONE ? rising : falling;
            if (flight != Flight.NONE) {
                packed |= flight.bits(outward);
                count++;
                single = flight;
                singleSide = outward;
            }
        }
        if (count > 1) return new SlopeCandidate(Profile.NONE, Direction.NORTH, packed, false);
        if (count == 1 && single == Flight.STEEP_FALL && !(support.getBlock() instanceof StairsBlock)) {
            return new SlopeCandidate(Profile.STEEP_45, singleSide.getOpposite(), 0, true);
        }
        return SlopeCandidate.AMBIGUOUS;
    }

    /** Two flight arms already meet at this landing, so a level diagonal would cut across their turn. */
    static boolean turnsThroughLanding(BlockView world, BlockPos corner, Direction first, Direction second) {
        return hasTurningArms(world, corner.down(), first, second, true)
                || hasTurningArms(world, corner.up(), first, second, false);
    }

    private static boolean hasTurningArms(BlockView world, BlockPos hub, Direction first, Direction second,
                                           boolean rising) {
        if (!isWall(world, hub)) return false;
        BlockPos below = hub.down();
        BlockState support = loadedState(world, below);
        Part part = partForSupport(world, below, support);
        if (part == Part.NONE && !(support.getBlock() instanceof StairsBlock)) return false;
        return landingArm(world, hub, support, part, first, rising) != Flight.NONE
                && landingArm(world, hub, support, part, second, rising) != Flight.NONE;
    }

    private static Flight landingArm(BlockView world, BlockPos hub, BlockState support, Part part,
                                      Direction outward, boolean rising) {
        Direction uphill = rising ? outward : outward.getOpposite();
        BlockPos end = hub.offset(outward).add(0, rising ? 1 : -1, 0);
        if (!(support.getBlock() instanceof StairsBlock) || isAlignedBottomStair(support, uphill)) {
            if (steepStairWall(world, end, uphill)) return rising ? Flight.STEEP_RISE : Flight.STEEP_FALL;
        }
        if (part == (rising ? Part.LOWER : Part.UPPER) && supportsShallowDirection(support, uphill)
                && isShallowRunWall(world, end, rising ? Part.UPPER : Part.LOWER, uphill)
                && provenShallowBranch(world, end, uphill, rising)) {
            return rising ? Flight.SHALLOW_RISE : Flight.SHALLOW_FALL;
        }
        return Flight.NONE;
    }

    private static boolean steepStairWall(BlockView world, BlockPos pos, Direction uphill) {
        return isWall(world, pos) && isAlignedBottomStair(loadedState(world, pos.down()), uphill);
    }

    private static boolean provenShallowBranch(BlockView world, BlockPos remote, Direction uphill, boolean rising) {
        return loadedState(world, remote.down()).getBlock() instanceof ShallowStairsBlockBase
                || isShallowRunWall(world, remote.offset(rising ? uphill : uphill.getOpposite()),
                        rising ? Part.LOWER : Part.UPPER, uphill);
    }

    private static boolean isPreferredShallowGrade(BlockView world, BlockPos foot, BlockPos head,
                                                    Direction uphill) {
        // An inward diagonal landing can share the same raised slab as a real
        // flight. Check the same pair from both ends so that a rejected arm
        // cannot still draw a second ramp into the side of that slab.
        BlockState footSupport = loadedState(world, foot.down());
        BlockState headSupport = loadedState(world, head.down());
        int footEvidence = -1;
        int headEvidence = -1;
        for (Direction other : Direction.Type.HORIZONTAL) {
            if (other == uphill) {
                continue;
            }
            if (supportsShallowDirection(headSupport, other)) {
                BlockPos otherFoot = head.offset(other.getOpposite()).down();
                if (isShallowRunWall(world, otherFoot, Part.LOWER, other)) {
                    if (headEvidence < 0) {
                        headEvidence = continuationEvidence(world, foot, head.offset(uphill), Part.LOWER, uphill);
                    }
                    if (continuationEvidence(world, otherFoot, head.offset(other), Part.LOWER, other) >= headEvidence
                            && !provenShallowBranch(world, foot, uphill, false)) {
                        return false;
                    }
                }
            }
            if (supportsShallowDirection(footSupport, other)) {
                BlockPos otherHead = foot.offset(other).up();
                if (isShallowRunWall(world, otherHead, Part.UPPER, other)) {
                    if (footEvidence < 0) {
                        footEvidence = continuationEvidence(world, head, foot.offset(uphill.getOpposite()),
                                Part.UPPER, uphill);
                    }
                    if (continuationEvidence(world, otherHead, foot.offset(other.getOpposite()),
                            Part.UPPER, other) >= footEvidence && !provenShallowBranch(world, head, uphill, true)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static int continuationEvidence(BlockView world, BlockPos neighbour, BlockPos beyond,
                                             Part expected, Direction uphill) {
        int alignment = loadedState(world, neighbour.down()).getBlock() instanceof ShallowStairsBlockBase ? 2 : 0;
        return alignment + (isShallowRunWall(world, beyond, expected, uphill) ? 1 : 0);
    }

    private static boolean hasSteepSlopeNeighbour(BlockView world,
                                                  BlockPos pos,
                                                  BlockState support,
                                                  Part part,
                                                  Direction uphill) {
        if (isAlignedBottomStair(support, uphill)) {
            return isSteepRunWall(world, pos.offset(uphill).up(), uphill)
                    || isSteepRunWall(world, pos.offset(uphill.getOpposite()).down(), uphill);
        }
        if (part != Part.LOWER) {
            return false;
        }
        BlockPos firstStairWallPos = pos.offset(uphill).up();
        return loadedState(world, firstStairWallPos).getBlock() instanceof DiagonalWallBlock
                && isAlignedBottomStair(loadedState(world, firstStairWallPos.down()), uphill);
    }

    private static boolean hasSlopeNeighbour(BlockView world,
                                             BlockPos pos,
                                             Part part,
                                             SlopeCandidate candidate,
                                             boolean uphillSide) {
        Direction uphill = candidate.uphill();
        Direction horizontal = uphillSide ? uphill : uphill.getOpposite();
        if (candidate.profile() == Profile.STEEP_45) {
            BlockPos neighbour = pos.offset(horizontal).add(0, uphillSide ? 1 : -1, 0);
            return isSteepRunWall(world, neighbour, uphill);
        }
        if (part == Part.LOWER) {
            BlockPos neighbour = uphillSide
                    ? pos.offset(uphill).up()
                    : pos.offset(uphill.getOpposite());
            return isShallowRunWall(world, neighbour, Part.UPPER, uphill);
        }
        if (part == Part.UPPER) {
            BlockPos neighbour = uphillSide
                    ? pos.offset(uphill)
                    : pos.offset(uphill.getOpposite()).down();
            return isShallowRunWall(world, neighbour, Part.LOWER, uphill);
        }
        return false;
    }

    private static boolean isShallowRunWall(BlockView world,
                                            BlockPos pos,
                                            Part expected,
                                            Direction uphill) {
        BlockState state = loadedState(world, pos);
        if (!(state.getBlock() instanceof DiagonalWallBlock)) {
            return false;
        }
        BlockPos below = pos.down();
        BlockState support = loadedState(world, below);
        return supportsShallowDirection(support, uphill) && partForSupport(world, below, support) == expected;
    }

    private static boolean supportsShallowDirection(BlockState support, Direction uphill) {
        if (!(support.getBlock() instanceof ShallowStairsBlockBase)) {
            return true;
        }
        return support.contains(Properties.STAIR_SHAPE)
                && support.contains(Properties.HORIZONTAL_FACING)
                && isAlignedShallowStair(
                        support.get(Properties.STAIR_SHAPE),
                        support.get(Properties.HORIZONTAL_FACING),
                        uphill
                );
    }

    private static boolean isSteepRunWall(BlockView world,
                                          BlockPos pos,
                                          Direction uphill) {
        BlockState state = loadedState(world, pos);
        if (!(state.getBlock() instanceof DiagonalWallBlock)) {
            return false;
        }
        BlockState support = loadedState(world, pos.down());
        return isAlignedBottomStair(support, uphill)
                || partForSupport(world, pos.down(), support) == Part.LOWER;
    }

    private static boolean isAlignedBottomStair(BlockState support, Direction uphill) {
        return support.contains(Properties.BLOCK_HALF)
                && support.contains(Properties.STAIR_SHAPE)
                && support.contains(Properties.HORIZONTAL_FACING)
                && isAlignedSteepStair(
                        support.getBlock() instanceof StairsBlock,
                        support.getBlock() instanceof ShallowStairsBlockBase,
                        support.get(Properties.BLOCK_HALF),
                        support.get(Properties.STAIR_SHAPE),
                        support.get(Properties.HORIZONTAL_FACING),
                        uphill
                );
    }

    static boolean isWall(BlockView world, BlockPos pos) {
        return loadedState(world, pos).getBlock() instanceof DiagonalWallBlock;
    }

    private static boolean isShallowFlatContinuation(BlockView world,
                                                     BlockPos pos,
                                                     Part part,
                                                     SlopeCandidate candidate) {
        if (part != Part.LOWER || candidate.profile() != Profile.SHALLOW_27) {
            return false;
        }
        Direction uphill = candidate.uphill();
        return isShallowFlatContinuation(
                part,
                candidate.profile(),
                isShallowRunWall(world, pos.offset(uphill.getOpposite()), Part.UPPER, uphill),
                isShallowRunWall(world, pos.offset(uphill).up(), Part.UPPER, uphill)
        );
    }

    /**
     * The wall above an ERYDON upper shallow stair uses the flat wall model at
     * the high handoff, but the support is still part of the incline. The
     * preceding upper-offramp supplies the small filler, and this position must
     * never be promoted to a stair-joint or periodic pier.
     */
    static boolean isPierFreeShallowStairEndpoint(BlockView world,
                                                  BlockState state,
                                                  BlockPos pos) {
        if (!(state.getBlock() instanceof DiagonalWallBlock)) {
            return false;
        }

        BlockState support = loadedState(world, pos.down());
        boolean upperShallowStair = support.getBlock() instanceof ShallowStairsBlockBase shallowStair
                && shallowStair.isTopHalf();
        if (!upperShallowStair) {
            return false;
        }

        Part part = partForSupport(world, pos.down());
        SlopeCandidate candidate = findSlopeCandidate(world, pos, part);
        if (candidate == null) {
            return false;
        }

        Direction uphill = candidate.uphill();
        return isPierFreeShallowStairEndpoint(
                part,
                candidate.profile(),
                isShallowRunWall(world, pos.offset(uphill.getOpposite()), Part.UPPER, uphill),
                isShallowRunWall(world, pos.offset(uphill).up(), Part.UPPER, uphill),
                upperShallowStair
        );
    }

    static boolean isPierFreeShallowStairEndpoint(Part part,
                                                  Profile profile,
                                                  boolean hasUpperBehind,
                                                  boolean hasUpperAhead,
                                                  boolean upperShallowStair) {
        return upperShallowStair
                && isShallowFlatContinuation(part, profile, hasUpperBehind, hasUpperAhead);
    }

    static boolean isShallowFlatContinuation(Part part,
                                             Profile profile,
                                             boolean hasUpperBehind,
                                             boolean hasUpperAhead) {
        return part == Part.LOWER
                && profile == Profile.SHALLOW_27
                && hasUpperBehind
                && !hasUpperAhead;
    }

    static Variant transitionVariant(Part part,
                                     Profile profile,
                                     boolean flatBelow,
                                     boolean flatAbove) {
        return transitionVariant(part, profile, flatBelow, flatAbove, false);
    }

    static Variant transitionVariant(Part part,
                                     Profile profile,
                                     boolean flatBelow,
                                     boolean flatAbove,
                                     boolean steepOnrampAnchor) {
        if (profile == Profile.STEEP_45
                && part == Part.LOWER
                && steepOnrampAnchor) {
            return Variant.ONRAMP;
        }
        boolean supportsOnramp = part == Part.LOWER;
        boolean supportsOfframp = profile == Profile.SHALLOW_27
                ? part == Part.UPPER
                : part == Part.LOWER;
        boolean onramp = flatBelow && supportsOnramp;
        boolean offramp = flatAbove && supportsOfframp;
        if (onramp == offramp) {
            return Variant.REGULAR;
        }
        return onramp ? Variant.ONRAMP : Variant.OFFRAMP;
    }

    static boolean isLowCornerBoundary(boolean hasFlatCorner,
                                       boolean continuesUphill,
                                       boolean continuesDownhill) {
        return hasFlatCorner && continuesUphill && !continuesDownhill;
    }

    static boolean isHighCornerBoundary(boolean hasFlatCorner,
                                        boolean continuesUphill,
                                        boolean continuesDownhill) {
        return hasFlatCorner && !continuesUphill && continuesDownhill;
    }

    static boolean isLowShallowTermination(Profile profile,
                                           boolean continuesUphill,
                                           boolean continuesDownhill) {
        return profile == Profile.SHALLOW_27
                && continuesUphill
                && !continuesDownhill;
    }

    static boolean isHighShallowTermination(Profile profile,
                                            boolean continuesUphill,
                                            boolean continuesDownhill) {
        return profile == Profile.SHALLOW_27
                && !continuesUphill
                && continuesDownhill;
    }

    public static List<Direction> flatCornerDirections(BlockState state, Direction uphill) {
        if (!(state.getBlock() instanceof DiagonalWallBlock) || uphill == null) {
            return List.of();
        }
        return flatCornerDirections(
                uphill,
                state.get(DiagonalWallBlock.NORTH_SHAPE),
                state.get(DiagonalWallBlock.EAST_SHAPE),
                state.get(DiagonalWallBlock.SOUTH_SHAPE),
                state.get(DiagonalWallBlock.WEST_SHAPE)
        );
    }

    /**
     * Returns only the vertical-run neighbours which belong to the same
     * incline. Flat neighbours remain the wall block's normal responsibility.
     * The reverse check is important at a flat endpoint: that endpoint has no
     * slope model of its own, but the adjacent onramp/offramp still points to it.
     */
    static List<BlockPos> connectedSlopeNeighbours(BlockView world, BlockPos pos) {
        BlockState state = loadedState(world, pos);
        if (!(state.getBlock() instanceof DiagonalWallBlock)) {
            return List.of();
        }

        Set<BlockPos> result = new LinkedHashSet<>();
        addExistingWalls(world, result, directSlopeNeighbours(world, state, pos));

        for (Direction direction : Direction.Type.HORIZONTAL) {
            for (int yOffset = -1; yOffset <= 1; yOffset++) {
                BlockPos candidatePos = pos.offset(direction).add(0, yOffset, 0);
                BlockState candidate = loadedState(world, candidatePos);
                if (!(candidate.getBlock() instanceof DiagonalWallBlock)) {
                    continue;
                }
                if (directSlopeNeighbours(world, candidate, candidatePos).contains(pos)) {
                    result.add(candidatePos.toImmutable());
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * A stair joint belongs to the genuinely flat wall immediately beyond an
     * incline endpoint. Transition models remain ordinary incline posts.
     */
    static boolean isFlatStairJoint(BlockView world, BlockState state, BlockPos pos) {
        if (!(state.getBlock() instanceof DiagonalWallBlock)
                || resolve(world, state, pos).isSlope()
                || isPierFreeShallowStairEndpoint(world, state, pos)) {
            return false;
        }

        for (BlockPos slopePos : connectedSlopeNeighbours(world, pos)) {
            BlockState slopeState = loadedState(world, slopePos);
            Mode slopeMode = resolve(world, slopeState, slopePos);
            if (isSlopeEndpoint(pos, slopePos, slopeMode)) {
                return true;
            }
        }
        return false;
    }

    static boolean isSlopeEndpoint(BlockPos candidate, BlockPos slopePos, Mode slopeMode) {
        if (slopeMode.isJunction()) {
            for (Direction side : Direction.Type.HORIZONTAL) {
                Mode arm = slopeMode.flight(side);
                if (arm.isSlope() && candidate.equals(slopePos.offset(side).add(0, arm.uphill() == side ? 1 : -1, 0))) {
                    return true;
                }
            }
            return false;
        }
        return slopeMode.isSlope()
                && (candidate.equals(uphillNeighbourPos(slopePos, slopeMode))
                || candidate.equals(downhillNeighbourPos(slopePos, slopeMode)));
    }

    static BlockPos uphillNeighbourPos(BlockPos pos, Mode mode) {
        if (!mode.isSlope()) {
            return pos;
        }
        if (mode.profile() == Profile.STEEP_45) {
            int yOffset = mode.variant() == Variant.OFFRAMP ? 0 : 1;
            return pos.offset(mode.uphill()).add(0, yOffset, 0);
        }
        int yOffset = mode.part() == Part.LOWER ? 1 : 0;
        return pos.offset(mode.uphill()).add(0, yOffset, 0);
    }

    static BlockPos downhillNeighbourPos(BlockPos pos, Mode mode) {
        if (!mode.isSlope()) {
            return pos;
        }
        if (mode.profile() == Profile.STEEP_45) {
            int yOffset = mode.variant() == Variant.ONRAMP ? 0 : -1;
            return pos.offset(mode.uphill().getOpposite()).add(0, yOffset, 0);
        }
        int yOffset = mode.part() == Part.UPPER ? -1 : 0;
        return pos.offset(mode.uphill().getOpposite()).add(0, yOffset, 0);
    }

    private static List<BlockPos> directSlopeNeighbours(BlockView world,
                                                         BlockState state,
                                                         BlockPos pos) {
        Mode mode = resolve(world, state, pos);
        if (!mode.isSlope()) {
            return List.of();
        }
        if (mode.isJunction()) {
            List<BlockPos> connected = new ArrayList<>(4);
            for (Direction side : Direction.Type.HORIZONTAL) {
                Mode arm = mode.flight(side);
                if (arm.isSlope()) connected.add(pos.offset(side).add(0, arm.uphill() == side ? 1 : -1, 0));
            }
            return connected;
        }
        return List.of(
                downhillNeighbourPos(pos, mode),
                uphillNeighbourPos(pos, mode)
        );
    }

    private static void addExistingWalls(BlockView world,
                                         Set<BlockPos> target,
                                         List<BlockPos> candidates) {
        for (BlockPos candidate : candidates) {
            if (loadedState(world, candidate).getBlock() instanceof DiagonalWallBlock) {
                target.add(candidate.toImmutable());
            }
        }
    }

    /**
     * Dynamic wall shapes are also queried while a chunk is being lit. Asking a
     * {@link ServerWorld} for an unavailable neighbouring chunk from that worker
     * can wait on the same chunk-lighting future and deadlock the integrated
     * server. ServerChunkManager#getWorldChunk is a non-blocking get-now lookup;
     * it returns null on the lighting worker rather than scheduling or awaiting
     * chunk work. Treat that neighbour as absent until a normal server-thread
     * render/collision query can resolve the authored incline.
     */
    private static BlockState loadedState(BlockView world, BlockPos pos) {
        if (world instanceof ServerWorld serverWorld) {
            WorldChunk chunk = serverWorld.getChunkManager().getWorldChunk(
                    pos.getX() >> 4,
                    pos.getZ() >> 4
            );
            return chunk == null
                    ? Blocks.VOID_AIR.getDefaultState()
                    : chunk.getBlockState(pos);
        }
        return world.getBlockState(pos);
    }

    static List<Direction> flatCornerDirections(Direction uphill,
                                                WallShape north,
                                                WallShape east,
                                                WallShape south,
                                                WallShape west) {
        List<Direction> result = new ArrayList<>(2);
        for (Direction direction : Direction.Type.HORIZONTAL) {
            if (direction.getAxis() != uphill.getAxis()
                    && cardinalShape(direction, north, east, south, west) != WallShape.NONE) {
                result.add(direction);
            }
        }
        return List.copyOf(result);
    }

    private static WallShape cardinalShape(BlockState state, Direction direction) {
        return cardinalShape(
                direction,
                state.get(DiagonalWallBlock.NORTH_SHAPE),
                state.get(DiagonalWallBlock.EAST_SHAPE),
                state.get(DiagonalWallBlock.SOUTH_SHAPE),
                state.get(DiagonalWallBlock.WEST_SHAPE)
        );
    }

    private static WallShape cardinalShape(Direction direction,
                                           WallShape north,
                                           WallShape east,
                                           WallShape south,
                                           WallShape west) {
        return switch (direction) {
            case NORTH -> north;
            case EAST -> east;
            case SOUTH -> south;
            case WEST -> west;
            default -> WallShape.NONE;
        };
    }

    private static boolean isLowerHalfLayer(VoxelShape shape) {
        if (shape.isEmpty()) {
            return false;
        }
        var bounds = shape.getBoundingBox();
        return near(bounds.minX, 0.0D)
                && near(bounds.maxX, 1.0D)
                && near(bounds.minY, 0.0D)
                && near(bounds.maxY, 0.5D)
                && near(bounds.minZ, 0.0D)
                && near(bounds.maxZ, 1.0D);
    }

    static Part partForShallowStair(boolean topHalf, StairShape shape) {
        if (shape == null) {
            return Part.NONE;
        }
        return topHalf ? Part.LOWER : Part.UPPER;
    }

    static Part partForSlab(SlabType type) {
        return switch (type) {
            case BOTTOM -> Part.UPPER;
            case DOUBLE -> Part.LOWER;
            case TOP -> Part.NONE;
        };
    }

    static Part partForLayer(int layers, boolean topAnchored) {
        if (layers == 8) {
            return Part.LOWER;
        }
        if (layers == 4 && !topAnchored) {
            return Part.UPPER;
        }
        return Part.NONE;
    }

    static Part partForMultifaceLayer(int layers, boolean north, boolean south,
                                      boolean east, boolean west, boolean up, boolean down) {
        if (!down || up || north || south || east || west) {
            return Part.NONE;
        }
        return partForLayer(layers, false);
    }

    static boolean isAlignedShallowStair(StairShape shape,
                                          Direction facing,
                                          Direction uphill) {
        return shape != null && (facing == uphill || switch (shape) {
            case INNER_LEFT, OUTER_LEFT -> facing.rotateYCounterclockwise() == uphill;
            case INNER_RIGHT, OUTER_RIGHT -> facing.rotateYClockwise() == uphill;
            case STRAIGHT -> false;
        });
    }

    static boolean isAlignedSteepStair(boolean stairBlock,
                                       boolean shallowStair,
                                       BlockHalf half,
                                       StairShape shape,
                                       Direction facing,
                                       Direction uphill) {
        return stairBlock
                && !shallowStair
                && half == BlockHalf.BOTTOM
                && isAlignedShallowStair(shape, facing, uphill);
    }

    private static boolean near(double first, double second) {
        return Math.abs(first - second) <= EPSILON;
    }

    public enum Part {
        NONE,
        LOWER,
        UPPER
    }

    public enum Profile {
        NONE,
        SHALLOW_27,
        STEEP_45
    }

    public enum Variant {
        REGULAR,
        ONRAMP,
        OFFRAMP
    }

    /** Transient per-side arms on one shared landing. Three bits per side fit in a single cache key. */
    private enum Flight {
        NONE(Part.NONE, Profile.NONE, Variant.REGULAR),
        SHALLOW_RISE(Part.LOWER, Profile.SHALLOW_27, Variant.ONRAMP),
        SHALLOW_FALL(Part.UPPER, Profile.SHALLOW_27, Variant.OFFRAMP),
        STEEP_RISE(Part.LOWER, Profile.STEEP_45, Variant.ONRAMP),
        STEEP_FALL(Part.LOWER, Profile.STEEP_45, Variant.OFFRAMP);

        private static final Flight[] BY_CODE = values();
        private static final int BITS_PER_SIDE = 3;
        private final Mode[] directions = new Mode[4];

        Flight(Part part, Profile profile, Variant variant) {
            for (Direction outward : Direction.Type.HORIZONTAL) {
                Direction uphill = variant == Variant.OFFRAMP ? outward.getOpposite() : outward;
                directions[outward.getHorizontal()] = profile == Profile.NONE ? Mode.NONE
                        : new Mode(part, uphill, profile, variant);
            }
        }

        int bits(Direction side) {
            return ordinal() << (BITS_PER_SIDE * side.getHorizontal());
        }

        static Mode at(int packed, Direction side) {
            int horizontal = side.getHorizontal();
            int code = (packed >> (BITS_PER_SIDE * horizontal)) & ((1 << BITS_PER_SIDE) - 1);
            return BY_CODE[code].directions[horizontal];
        }
    }

    public record Mode(Part part,
                       Direction uphill,
                       Profile profile,
                       Variant variant,
                       int flights) {
        public Mode(Part part, Direction uphill, Profile profile, Variant variant) {
            this(part, uphill, profile, variant, 0);
        }
        public static final Mode NONE = new Mode(
                Part.NONE,
                Direction.NORTH,
                Profile.NONE,
                Variant.REGULAR
        );

        public boolean isSlope() {
            return isJunction() || part != Part.NONE && profile != Profile.NONE;
        }

        public boolean isJunction() { return flights != 0; }

        public Mode flight(Direction outward) {
            return Flight.at(flights, outward);
        }
    }

    private record SlopeCandidate(Profile profile, Direction uphill, int flights, boolean descendingLanding) {
        private SlopeCandidate(Profile profile, Direction uphill) { this(profile, uphill, 0, false); }
        private static final SlopeCandidate AMBIGUOUS = new SlopeCandidate(
                Profile.NONE,
                Direction.NORTH
        );
    }
}
