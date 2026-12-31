package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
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
import java.util.List;
import java.util.Set;

/**
 * Detects the support patterns used by Georgian walls on 1:2 and 1:1 stairs and ramps.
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

        BlockPos below = pos.down();
        BlockState support = loadedState(world, below);
        Part supportPart = partForSupport(world, below, support);
        SlopeCandidate candidate = findSlopeCandidate(world, state, pos, supportPart, support);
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
        if (isShallowFlatContinuation(world, state, pos, supportPart, candidate)) {
            return Mode.NONE;
        }

        boolean continuesUphill = hasSlopeNeighbour(world, state, pos, supportPart, candidate, true);
        boolean continuesDownhill = hasSlopeNeighbour(world, state, pos, supportPart, candidate, false);
        boolean flatBelow = false;
        boolean flatAbove = false;
        if (candidate.profile() == Profile.STEEP_45) {
            int rails = railConnections < 0 ? GeorgianWallJunction.railConnections(world, pos, state) : railConnections;
            int axial = GeorgianWallJunction.bit(candidate.uphill()) | GeorgianWallJunction.bit(candidate.uphill().getOpposite());
            boolean hasFlatCorner = (rails & ~axial) != 0;
            flatAbove = !continuesUphill && (rails & GeorgianWallJunction.bit(candidate.uphill())) != 0;
            flatBelow = !continuesDownhill && ((rails & GeorgianWallJunction.bit(candidate.uphill().getOpposite())) != 0
                    || isWall(world, pos.offset(candidate.uphill().getOpposite()).down(), state));
            flatBelow |= isLowCornerBoundary(hasFlatCorner, continuesUphill, continuesDownhill);
            flatAbove |= isHighCornerBoundary(hasFlatCorner, continuesUphill, continuesDownhill);
        } else if (supportPart == Part.UPPER && continuesUphill) {
            // The next full-height section is a level landing unless a raised
            // half-height section follows it. Keep reads inside chunk meshers'
            // two-block boundary, even when that landing branches again.
            flatAbove = !isShallowRunWall(world, state, pos.offset(candidate.uphill(), 2).up(), Part.UPPER,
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
                && !isAlignedSteepSupport(support, candidate.uphill());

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
        GeorgianWallSupport incline = GeorgianWallSupport.of(support);
        if (incline.shallow()) return incline.shallowPart();
        // Smooth wedges use their facing, never their bounding box. Other mods' stairs
        // retain the original shape checks below for custom full or half-height supports.
        if (incline != GeorgianWallSupport.OTHER && !(support.getBlock() instanceof StairsBlock)) return Part.NONE;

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

        // A loaded support can have its own shape hook that reads across a chunk edge.
        // Give that hook the same ready-chunk boundary as the original support lookup.
        world = LoadedInteractionView.of(world);
        VoxelShape outline = support.getOutlineShape(world, supportPos, ShapeContext.absent());
        if (isLowerHalfLayer(outline)) {
            return Part.UPPER;
        }

        VoxelShape collision = support.getCollisionShape(world, supportPos, ShapeContext.absent());
        return Block.isShapeFullCube(collision) ? Part.LOWER : Part.NONE;
    }

    private static SlopeCandidate findSlopeCandidate(BlockView world, BlockState state, BlockPos pos,
                                                      Part part, BlockState support) {
        // A slab at a landing can see several full-height side walls at its
        // own Y. The wall one level away identifies the genuine flight.
        SlopeCandidate gradeChange = null;
        SlopeCandidate level = null;
        boolean sawShallowGrade = false;
        GeorgianWallSupport incline = GeorgianWallSupport.of(support);
        boolean fullLanding = part == Part.LOWER && incline == GeorgianWallSupport.OTHER;
        // On a full landing a same-height half-support can only be the end of
        // a shallow flight (a flat continuation). Without a wall a level up
        // or down there is no incline to resolve, even at a junction.
        if (fullLanding && !hasVerticalNeighbour(world, state, pos)) return null;
        boolean shallowCorner = incline.shallow() && GeorgianWallSupport.turn(support) != StairShape.STRAIGHT;
        boolean hasDescendingStair = false;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            if (part != Part.NONE && supportsShallowDirection(support, direction)) {
                boolean lower = part == Part.LOWER;
                Part other = lower ? Part.UPPER : Part.LOWER;
                BlockPos gradedNeighbour = lower
                        ? pos.offset(direction).up()
                        : pos.offset(direction.getOpposite()).down();
                if (isShallowRunWall(world, state, gradedNeighbour, other, direction)) {
                    sawShallowGrade = true;
                    BlockPos foot = lower ? pos : gradedNeighbour;
                    BlockPos head = lower ? gradedNeighbour : pos;
                    if (isPreferredShallowGrade(world, state, foot, head, direction)) {
                        if (gradeChange != null) {
                            return sharedLanding(world, state, pos, support, part);
                        }
                        gradeChange = new SlopeCandidate(Profile.SHALLOW_27, direction);
                    }
                } else if (gradeChange == null && level != SlopeCandidate.AMBIGUOUS
                        && !shallowCorner
                        && isShallowRunWall(world, state, pos.offset(lower ? direction.getOpposite() : direction),
                                other, direction)) {
                    level = level == null ? new SlopeCandidate(Profile.SHALLOW_27, direction)
                            : SlopeCandidate.AMBIGUOUS;
                }
            }
            if (hasSteepSlopeNeighbour(world, state, pos, support, part, direction)) {
                if (gradeChange != null) {
                    return sharedLanding(world, state, pos, support, part);
                }
                gradeChange = new SlopeCandidate(Profile.STEEP_45, direction);
            }
            if (fullLanding && !hasDescendingStair) {
                hasDescendingStair = steepStairWall(world, state, pos.offset(direction).down(), direction.getOpposite());
            }
        }
        if (hasDescendingStair) {
            return sharedLanding(world, state, pos, support, part);
        }
        if (gradeChange != null) {
            return gradeChange;
        }
        return sawShallowGrade ? SlopeCandidate.AMBIGUOUS : level;
    }

    private static boolean hasVerticalNeighbour(BlockView world, BlockState state, BlockPos pos) {
        BlockPos.Mutable probe = new BlockPos.Mutable();
        for (Direction side : Direction.Type.HORIZONTAL) {
            probe.set(pos).move(side).move(Direction.DOWN);
            if (isWall(world, probe, state) || isWall(world, probe.move(Direction.UP, 2), state)) return true;
        }
        return false;
    }

    private static SlopeCandidate sharedLanding(BlockView world, BlockState state, BlockPos pos,
                                                 BlockState support, Part part) {
        int packed = 0;
        int count = 0;
        Flight single = Flight.NONE;
        Direction singleSide = Direction.NORTH;
        for (Direction outward : Direction.Type.HORIZONTAL) {
            Flight rising = landingArm(world, state, pos, support, part, outward, true, false);
            Flight falling = landingArm(world, state, pos, support, part, outward, false, false);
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
        if (count == 1 && single == Flight.STEEP_FALL && GeorgianWallSupport.of(support) == GeorgianWallSupport.OTHER) {
            return new SlopeCandidate(Profile.STEEP_45, singleSide.getOpposite(), 0, true);
        }
        return SlopeCandidate.AMBIGUOUS;
    }

    /** Two flight arms already meet at this landing, so a level diagonal would cut across their turn. */
    static boolean turnsThroughLanding(BlockView world, BlockPos corner, Direction first, Direction second,
                                       BlockState state) {
        return hasTurningArms(world, state, corner.down(), first, second, true)
                || hasTurningArms(world, state, corner.up(), first, second, false);
    }

    private static boolean hasTurningArms(BlockView world, BlockState state, BlockPos hub,
                                          Direction first, Direction second, boolean rising) {
        if (!isWall(world, hub, state)) return false;
        BlockPos below = hub.down();
        BlockState support = loadedState(world, below);
        Part part = partForSupport(world, below, support);
        if (part == Part.NONE && GeorgianWallSupport.of(support) == GeorgianWallSupport.OTHER) return false;
        // The first arm points back to the wall being placed. Its old world state can still be air.
        return landingArm(world, state, hub, support, part, first, rising, true) != Flight.NONE
                && landingArm(world, state, hub, support, part, second, rising, false) != Flight.NONE;
    }

    private static Flight landingArm(BlockView world, BlockState state, BlockPos hub, BlockState support,
                                     Part part, Direction outward, boolean rising, boolean ownerAtEnd) {
        Direction uphill = rising ? outward : outward.getOpposite();
        BlockPos end = hub.offset(outward).add(0, rising ? 1 : -1, 0);
        if (!ownerAtEnd && !isWall(world, end, state)) return Flight.NONE;
        if ((GeorgianWallSupport.of(support) == GeorgianWallSupport.OTHER || isAlignedSteepSupport(support, uphill))
                && isAlignedSteepSupport(loadedState(world, end.down()), uphill)) {
            return rising ? Flight.STEEP_RISE : Flight.STEEP_FALL;
        }
        if (part == (rising ? Part.LOWER : Part.UPPER) && supportsShallowDirection(support, uphill)
                && hasShallowSupport(world, end, rising ? Part.UPPER : Part.LOWER, uphill)
                && provenShallowBranch(world, state, end, uphill, rising)) {
            return rising ? Flight.SHALLOW_RISE : Flight.SHALLOW_FALL;
        }
        return Flight.NONE;
    }

    private static boolean steepStairWall(BlockView world, BlockState state, BlockPos pos, Direction uphill) {
        return isWall(world, pos, state) && isAlignedSteepSupport(loadedState(world, pos.down()), uphill);
    }

    private static boolean provenShallowBranch(BlockView world, BlockState state, BlockPos remote,
                                                Direction uphill, boolean rising) {
        return GeorgianWallSupport.of(loadedState(world, remote.down())).shallow()
                || isShallowRunWall(world, state, remote.offset(rising ? uphill : uphill.getOpposite()),
                        rising ? Part.LOWER : Part.UPPER, uphill);
    }

    private static boolean isPreferredShallowGrade(BlockView world, BlockState state, BlockPos foot, BlockPos head,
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
                if (isShallowRunWall(world, state, otherFoot, Part.LOWER, other)) {
                    if (headEvidence < 0) {
                        headEvidence = continuationEvidence(world, state, foot, head.offset(uphill), Part.LOWER, uphill);
                    }
                    if (continuationEvidence(world, state, otherFoot, head.offset(other), Part.LOWER, other) >= headEvidence
                            && !provenShallowBranch(world, state, foot, uphill, false)) {
                        return false;
                    }
                }
            }
            if (supportsShallowDirection(footSupport, other)) {
                BlockPos otherHead = foot.offset(other).up();
                if (isShallowRunWall(world, state, otherHead, Part.UPPER, other)) {
                    if (footEvidence < 0) {
                        footEvidence = continuationEvidence(world, state, head, foot.offset(uphill.getOpposite()),
                                Part.UPPER, uphill);
                    }
                    if (continuationEvidence(world, state, otherHead, foot.offset(other.getOpposite()),
                            Part.UPPER, other) >= footEvidence && !provenShallowBranch(world, state, head, uphill, true)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static int continuationEvidence(BlockView world, BlockState state, BlockPos neighbour, BlockPos beyond,
                                             Part expected, Direction uphill) {
        int alignment = GeorgianWallSupport.of(loadedState(world, neighbour.down())).shallow() ? 2 : 0;
        return alignment + (isShallowRunWall(world, state, beyond, expected, uphill) ? 1 : 0);
    }

    private static boolean hasSteepSlopeNeighbour(BlockView world, BlockState state,
                                                  BlockPos pos,
                                                  BlockState support,
                                                  Part part,
                                                  Direction uphill) {
        if (isAlignedSteepSupport(support, uphill)) {
            return isSteepRunWall(world, state, pos.offset(uphill).up(), uphill)
                    || isSteepRunWall(world, state, pos.offset(uphill.getOpposite()).down(), uphill);
        }
        if (part != Part.LOWER) {
            return false;
        }
        return steepStairWall(world, state, pos.offset(uphill).up(), uphill);
    }

    private static boolean hasSlopeNeighbour(BlockView world, BlockState state,
                                             BlockPos pos,
                                             Part part,
                                             SlopeCandidate candidate,
                                             boolean uphillSide) {
        Direction uphill = candidate.uphill();
        Direction horizontal = uphillSide ? uphill : uphill.getOpposite();
        if (candidate.profile() == Profile.STEEP_45) {
            BlockPos neighbour = pos.offset(horizontal).add(0, uphillSide ? 1 : -1, 0);
            return isSteepRunWall(world, state, neighbour, uphill);
        }
        if (part == Part.LOWER) {
            BlockPos neighbour = uphillSide
                    ? pos.offset(uphill).up()
                    : pos.offset(uphill.getOpposite());
            return isShallowRunWall(world, state, neighbour, Part.UPPER, uphill);
        }
        if (part == Part.UPPER) {
            BlockPos neighbour = uphillSide
                    ? pos.offset(uphill)
                    : pos.offset(uphill.getOpposite()).down();
            return isShallowRunWall(world, state, neighbour, Part.LOWER, uphill);
        }
        return false;
    }

    private static boolean isShallowRunWall(BlockView world, BlockState state,
                                            BlockPos pos,
                                            Part expected,
                                            Direction uphill) {
        return isWall(world, pos, state) && hasShallowSupport(world, pos, expected, uphill);
    }

    private static boolean hasShallowSupport(BlockView world, BlockPos pos, Part expected, Direction uphill) {
        BlockPos below = pos.down();
        BlockState support = loadedState(world, below);
        return supportsShallowDirection(support, uphill) && partForSupport(world, below, support) == expected;
    }

    private static boolean supportsShallowDirection(BlockState support, Direction uphill) {
        return !GeorgianWallSupport.of(support).shallow() || GeorgianWallSupport.follows(support, uphill);
    }

    private static boolean isSteepRunWall(BlockView world, BlockState state,
                                          BlockPos pos,
                                          Direction uphill) {
        if (!isWall(world, pos, state)) return false;
        BlockState support = loadedState(world, pos.down());
        return isAlignedSteepSupport(support, uphill)
                || partForSupport(world, pos.down(), support) == Part.LOWER;
    }

    private static boolean isAlignedSteepSupport(BlockState support, Direction uphill) {
        return GeorgianWallSupport.of(support) == GeorgianWallSupport.STEEP && GeorgianWallSupport.follows(support, uphill);
    }

    // The caller's state also covers placement before a wall is present in the world.
    static boolean isWall(BlockView world, BlockPos pos, BlockState owner) {
        return DiagonalWallBlock.sameStyle(owner, loadedState(world, pos));
    }

    private static boolean isShallowFlatContinuation(BlockView world, BlockState state,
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
                isShallowRunWall(world, state, pos.offset(uphill.getOpposite()), Part.UPPER, uphill),
                isShallowRunWall(world, state, pos.offset(uphill).up(), Part.UPPER, uphill)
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

        BlockPos below = pos.down();
        BlockState support = loadedState(world, below);
        boolean upperShallowStair = GeorgianWallSupport.of(support) == GeorgianWallSupport.SHALLOW_UPPER;
        if (!upperShallowStair) {
            return false;
        }

        Part part = partForSupport(world, below, support);
        SlopeCandidate candidate = findSlopeCandidate(world, state, pos, part, support);
        if (candidate == null) {
            return false;
        }

        Direction uphill = candidate.uphill();
        return isPierFreeShallowStairEndpoint(
                part,
                candidate.profile(),
                isShallowRunWall(world, state, pos.offset(uphill.getOpposite()), Part.UPPER, uphill),
                isShallowRunWall(world, state, pos.offset(uphill).up(), Part.UPPER, uphill),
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
     * The caller has already included every same-height neighbour. Only
     * resolve flights when an actual wall is present one level away.
     * The reverse check is important at a flat endpoint: that endpoint has no
     * slope model of its own, but the adjacent onramp/offramp still points to it.
     */
    static void addVerticalNeighbours(BlockView world, BlockPos pos, Set<BlockPos> result) {
        BlockState owner = null;
        List<BlockPos> direct = null;
        BlockPos.Mutable probe = new BlockPos.Mutable();
        for (Direction direction : Direction.Type.HORIZONTAL) {
            for (int yOffset = -1; yOffset <= 1; yOffset += 2) {
                probe.set(pos).move(direction).move(0, yOffset, 0);
                BlockState candidate = loadedState(world, probe);
                if (!(candidate.getBlock() instanceof DiagonalWallBlock)) continue;
                if (owner == null) owner = loadedState(world, pos);
                if (!DiagonalWallBlock.sameStyle(owner, candidate)) continue;
                if (direct == null) direct = directSlopeNeighbours(world, owner, pos);
                BlockPos candidatePos = probe.toImmutable();
                if (direct.contains(candidatePos) || directSlopeNeighbours(world, candidate, candidatePos).contains(pos)) {
                    result.add(candidatePos);
                }
            }
        }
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

    /**
     * Dynamic wall shapes are also queried while a chunk is being lit. Asking a
     * {@link ServerWorld} for an unavailable neighbouring chunk from that worker
     * can wait on the same chunk-lighting future and deadlock the integrated
     * server. ServerChunkManager#getWorldChunk is a non-blocking get-now lookup;
     * it returns null on the lighting worker rather than scheduling or awaiting
     * chunk work. Treat that neighbour as absent until a normal server-thread
     * render/collision query can resolve the authored incline.
     */
    static BlockState loadedState(BlockView world, BlockPos pos) {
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
