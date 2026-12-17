package com.oliver.erydon.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.util.math.Direction;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.block.enums.StairShape;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached interaction shapes for the authored Georgian wall incline models.
 *
 * <p>The visual models contain many small circular and bevel elements. Using
 * every element as collision would be needlessly expensive, so these shapes
 * follow the pieces which materially affect interaction: the three posts,
 * lower ramp, upper handrail, transition extensions, and any flat corner arm.
 * Rotated pieces use eight narrow steps per model section.</p>
 */
final class GeorgianWallInteractionShapes {
    private static final int SLOPE_SLICES = 8;
    private static final Map<ShapeKey, VoxelShape> CACHE = new ConcurrentHashMap<>();
    private static final Map<BaseKey, VoxelShape> BASE_CACHE =
            new ConcurrentHashMap<>();
    private static final Map<NorthShapeKey, VoxelShape> NORTH_CACHE = new ConcurrentHashMap<>();

    private static final VoxelShape NORTH_FLAT_ARM = VoxelShapes.union(
            box(4.75D, 0.0D, 0.0D, 11.25D, 1.5D, 8.0D),
            box(5.0D, 13.5D, 0.0D, 11.0D, 15.0D, 8.0D),
            box(5.5D, 1.5D, 0.0D, 10.5D, 16.0D, 2.5D)
    );
    private static final VoxelShape CENTRE_POST = box(4, 0, 4, 12, 16, 12);
    private static final VoxelShape SHALLOW_BALUSTER = box(5.5, 0, 5.5, 10.5, 17, 10.5);
    private static final VoxelShape STEEP_BALUSTER = box(5.5, -2.5, 5.5, 10.5, 17.5, 10.5);
    private static final VoxelShape NORTH_SHALLOW_LANDING_FILLER =
            box(4.75, -7.0006, -15.82177, 11.25, 1.4994, 0.17823);
    private static final Map<LevelArm, VoxelShape> LEVEL_ARM_CACHE = new ConcurrentHashMap<>();
    private static final Map<FootingKey, VoxelShape> FOOTINGS = new ConcurrentHashMap<>();

    private GeorgianWallInteractionShapes() {
    }

    private record ColumnJoin(VoxelShape wall, int sides) {}

    // Level and inclined rails share this bounded, material-independent cache.
    private static final class ColumnEnds {
        private static final int REACH = GeorgianWallJunction.COLUMN_REACH;
        private static final VoxelShape NORTH = VoxelShapes.union(
                box(4.75, 0, -REACH, 11.25, 1.5, 0),
                box(5.5, 13.5, -REACH, 10.5, 14, 0),
                box(5.25, 14, -REACH, 10.75, 14.5, 0),
                box(5, 14.5, -REACH, 11, 15, 0));
        private static final LoadingCache<ColumnJoin, VoxelShape> CACHE = CacheBuilder.newBuilder()
                .maximumSize(256).build(CacheLoader.from(ColumnEnds::join));

        private static final LoadingCache<ShapeKey, VoxelShape> SLOPES = CacheBuilder.newBuilder()
                .maximumSize(256).build(CacheLoader.from(key -> join(
                        new ColumnJoin(railShape(key), key.columns()))));

        private static VoxelShape join(ColumnJoin key) {
            VoxelShape joined = key.wall();
            for (Direction side : Direction.Type.HORIZONTAL) {
                if ((key.sides() & GeorgianWallJunction.bit(side)) != 0) {
                    joined = VoxelShapes.union(joined, rotateNorthTo(NORTH, side));
                }
            }
            return joined;
        }
    }

    static VoxelShape withColumnEnds(VoxelShape wall, int columns) {
        return columns == 0 ? wall : ColumnEnds.CACHE.getUnchecked(new ColumnJoin(wall, columns));
    }

    static VoxelShape shapeFor(GeorgianWallSlopeResolver.Mode mode, int flatArmMask) {
        return shapeFor(mode, flatArmMask, false);
    }

    static VoxelShape shapeFor(GeorgianWallSlopeResolver.Mode mode, int flatArmMask, boolean pier) {
        return shapeFor(mode, flatArmMask, pier, GeorgianWallPierFooting.FLAT);
    }

    static VoxelShape shapeFor(GeorgianWallSlopeResolver.Mode mode, int flatArmMask, boolean pier,
                               GeorgianWallPierFooting footing) {
        return shapeFor(mode, flatArmMask, 0, pier, footing);
    }

    static VoxelShape shapeFor(GeorgianWallSlopeResolver.Mode mode, int flatArmMask, int columns, boolean pier,
                               GeorgianWallPierFooting footing) {
        if (!mode.isSlope()) {
            return VoxelShapes.empty();
        }
        ShapeKey key = new ShapeKey(mode, flatArmMask, columns, pier, footing);
        return columns == 0 ? CACHE.computeIfAbsent(key, GeorgianWallInteractionShapes::railShape)
                : ColumnEnds.SLOPES.getUnchecked(key);
    }

    private static VoxelShape railShape(ShapeKey key) {
        GeorgianWallSlopeResolver.Mode mode = key.mode();
        // A column does not need a full block of landing filler underneath it.
        int landingArms = key.flatArmMask() & ~key.columns();
        int centreRise = GeorgianWallJunction.centreRise(mode);
        boolean junction = (key.flatArmMask() != 0 || key.pier())
                && mode.variant() != GeorgianWallSlopeResolver.Variant.REGULAR;
        VoxelShape shape;
        if (mode.isJunction()) {
            shape = VoxelShapes.empty();
            for (Direction outward : Direction.Type.HORIZONTAL) {
                GeorgianWallSlopeResolver.Mode flight = mode.flight(outward);
                if (flight.isSlope()) {
                    shape = VoxelShapes.union(shape, baseShape(flight, true, landingArms));
                }
            }
        } else {
            shape = baseShape(mode, junction, landingArms);
        }
        boolean usePierStubs = key.pier() && centreRise == 0;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            if (!usePierStubs && (key.flatArmMask() & GeorgianWallJunction.bit(direction)) != 0) {
                shape = VoxelShapes.union(shape, levelArm(direction, false, centreRise));
            }
            if ((key.flatArmMask() & GeorgianWallJunction.diagonalBit(direction)) != 0) {
                shape = VoxelShapes.union(shape, levelArm(direction, true, centreRise));
            }
        }
        if (key.pier()) {
            VoxelShape centre = DiagonalWallBlock.jointPierShape(usePierStubs ? key.flatArmMask() & 15 : 0);
            double top = centreRise / 16D;
            VoxelShape joint = VoxelShapes.union(shape, centre.offset(0, top, 0));
            if (key.footing().rise() == 0 && key.footing().highEdge() >= top) return joint;
            var foot = FOOTINGS.computeIfAbsent(new FootingKey(key.footing(), centreRise),
                    GeorgianWallInteractionShapes::footingShape);
            return VoxelShapes.union(joint, foot);
        }
        if (mode.isJunction() || junction) return VoxelShapes.union(shape, CENTRE_POST);
        if (mode.variant() == GeorgianWallSlopeResolver.Variant.REGULAR) {
            VoxelShape baluster = mode.profile() == GeorgianWallSlopeResolver.Profile.STEEP_45
                    ? STEEP_BALUSTER : SHALLOW_BALUSTER.offset(0, centreRise / 16D, 0);
            return VoxelShapes.union(shape, baluster);
        }
        return shape;
    }

    private static VoxelShape footingShape(FootingKey key) {
        // The bottom course has the same square footprint as the native Georgian pier.
        float lo = 2.13133F / 16F, hi = 1 - lo;
        float top = key.rise() / 16F;
        GeorgianWallPierFooting terrain = key.footing();
        if (terrain.rise() == 0) return VoxelShapes.cuboid(lo, terrain.highEdge(), lo, hi, top, hi);
        boolean corner = terrain.turn() != StairShape.STRAIGHT;
        int nx = corner || terrain.uphill().getAxis() == Direction.Axis.X ? SLOPE_SLICES : 1;
        int nz = corner || terrain.uphill().getAxis() == Direction.Axis.Z ? SLOPE_SLICES : 1;
        VoxelShape result = VoxelShapes.empty();
        for (int ix = 0; ix < nx; ix++) {
            float x0 = lo + (hi - lo) * ix / nx, x1 = lo + (hi - lo) * (ix + 1) / nx;
            for (int iz = 0; iz < nz; iz++) {
                float z0 = lo + (hi - lo) * iz / nz, z1 = lo + (hi - lo) * (iz + 1) / nz;
                float bottom = Math.min(Math.min(terrain.height(x0, z0), terrain.height(x0, z1)),
                        Math.min(terrain.height(x1, z0), terrain.height(x1, z1)));
                if (bottom < top) result = VoxelShapes.combine(result,
                        VoxelShapes.cuboid(x0, bottom, z0, x1, top, z1), BooleanBiFunction.OR);
            }
        }
        return result.simplify();
    }

    private static VoxelShape baseShape(GeorgianWallSlopeResolver.Mode mode, boolean junction, int levelArms) {
        VoxelShape shape = BASE_CACHE.computeIfAbsent(new BaseKey(mode, junction), ignored -> rotateNorthTo(
                NORTH_CACHE.computeIfAbsent(new NorthShapeKey(mode.part(), mode.profile(), mode.variant(), junction),
                        unused -> junction ? createNorthJunction(mode) : createNorthSlopeShape(mode)),
                mode.uphill()));
        if (GeorgianWallJunction.hasShallowLandingFiller(mode, levelArms)) {
            return VoxelShapes.union(shape, rotateNorthTo(NORTH_SHALLOW_LANDING_FILLER, mode.uphill()));
        }
        return shape;
    }

    private static VoxelShape levelArm(Direction facing, boolean diagonal, int rise) {
        return LEVEL_ARM_CACHE.computeIfAbsent(new LevelArm(facing, diagonal, rise), key -> {
            if (!diagonal && rise == 0) return rotateNorthTo(NORTH_FLAT_ARM, facing);
            VoxelShape endPost = diagonal ? box(13.5, 1.5, -1, 17, 16, 2.5)
                    : box(5.5, 1.5, 0, 10.5, 16, 2.5);
            return rotateNorthTo(VoxelShapes.union(endPost, levelRail(0, 1.5, 3.25, diagonal, rise),
                    levelRail(13.5, 15, 3, diagonal, rise)), facing);
        });
    }

    private static VoxelShape levelRail(double minY, double maxY, double halfWidth, boolean diagonal, int rise) {
        double half = diagonal ? halfWidth * Math.sqrt(0.5D) : halfWidth;
        VoxelShape result = VoxelShapes.empty();
        for (int i = 0; i < 8; i++) {
            double y0 = rise * (8 - i) / 8D;
            double y1 = rise * (7 - i) / 8D;
            result = VoxelShapes.union(result, box(8 + (diagonal ? i : 0) - half, minY + Math.min(y0, y1),
                    7 - i - (diagonal ? half : 0), 8 + (diagonal ? i + 1 : 0) + half,
                    maxY + Math.max(y0, y1), 8 - i + (diagonal ? half : 0)));
        }
        return result;
    }

    private static VoxelShape createNorthJunction(GeorgianWallSlopeResolver.Mode mode) {
        if (mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27) {
            // Match the model's half-block displacement of the level end.
            if (mode.part() == GeorgianWallSlopeResolver.Part.LOWER) {
                return VoxelShapes.union(rotatedXElement(4.75, -3, -0.73, 11.25, 5.5, 17.389, 4.75, 8, 26.565, 0, -8),
                        rotatedXElement(5, 18, 0.056, 11, 19.5, 18.215, 18.75, 8, 26.565, 0, -8),
                        box(5.5, 8, 0, 10.5, 25, 2.5));
            }
            return VoxelShapes.union(rotatedXElement(4.75, -11, -1.12, 11.25, -2.5, 17.159, -3.25, 8, 26.565, 8, 0),
                    rotatedXElement(5, 10, -0.014, 11, 11.5, 17.945, 10.75, 8, 26.565, 8, 0),
                    box(5.5, -8, 13.5, 10.5, 9, 16));
        }
        VoxelShape result = VoxelShapes.empty();
        if (GeorgianWallJunction.hasUphillIncline(mode)) {
            result = VoxelShapes.union(result,
                    rotatedXElement(4.75, -5.5, -2.814, 11.25, 0.25, 6.503, 0.75, 8, 45),
                    rotatedXElement(5, 13.5, -3.314, 11, 15, 8.323, 14.25, 8, 45),
                    box(5.5, 5.5, 0, 10.5, 25.5, 2.5));
        }
        if (GeorgianWallJunction.hasDownhillIncline(mode)) {
            result = VoxelShapes.union(result,
                    rotatedXElement(4.75, -5.5, 6.426, 11.25, 0.25, 19.813, 0.75, 8, 45),
                    rotatedXElement(5, 13.5, 7.686, 11, 15, 19.313, 14.25, 8, 45),
                    box(5.5, -10.5, 13.5, 10.5, 9.5, 16));
        }
        return result;
    }

    private static VoxelShape createNorthSlopeShape(GeorgianWallSlopeResolver.Mode mode) {
        if (mode.profile() == GeorgianWallSlopeResolver.Profile.STEEP_45) {
            return switch (mode.variant()) {
                case ONRAMP -> steepOnramp();
                case OFFRAMP -> steepOfframp();
                case REGULAR -> steepRegular();
            };
        }
        if (mode.part() == GeorgianWallSlopeResolver.Part.UPPER) {
            return mode.variant() == GeorgianWallSlopeResolver.Variant.OFFRAMP
                    ? shallowUpperOfframp()
                    : shallowUpper();
        }
        return mode.variant() == GeorgianWallSlopeResolver.Variant.ONRAMP
                ? shallowLowerOnramp()
                : shallowLower();
    }

    private static VoxelShape shallowUpper() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -11.0D, -0.73D, 11.25D, -2.5D, 17.159D,
                        -3.25D, 8.0D, 26.565D),
                rotatedXElement(5.0D, 10.0D, 0.056D, 11.0D, 11.5D, 17.945D,
                        10.75D, 8.0D, 26.565D)
        );
        return addPosts(
                shape,
                new Post(0.0D, 2.5D, 0.0D, 17.0D),
                new Post(13.5D, 16.0D, -8.0D, 9.0D)
        );
    }

    private static VoxelShape shallowLower() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -3.0D, -0.73D, 11.25D, 5.5D, 17.159D,
                        4.75D, 8.0D, 26.565D),
                rotatedXElement(5.0D, 18.0D, 0.056D, 11.0D, 19.5D, 17.945D,
                        18.75D, 8.0D, 26.565D)
        );
        return addPosts(
                shape,
                new Post(0.0D, 2.5D, 8.0D, 25.0D),
                new Post(13.5D, 16.0D, 0.0D, 17.0D)
        );
    }

    private static VoxelShape shallowLowerOnramp() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -3.0D, -0.73D, 11.25D, 5.5D, 17.389D,
                        4.75D, 8.0D, 26.565D),
                rotatedXElement(5.0D, 18.0D, 0.056D, 11.0D, 19.5D, 18.215D,
                        18.75D, 8.0D, 26.565D),
                box(4.75D, 0.0D, 16.161D, 11.25D, 1.5D, 19.25D),
                box(5.0D, 13.5D, 16.801D, 11.0D, 15.0D, 18.97D)
        );
        return addPosts(
                shape,
                new Post(0.0D, 2.5D, 8.0D, 25.0D),
                new Post(5.5D, 10.5D, 4.0D, 21.0D),
                new Post(13.5D, 18.5D, 0.0D, 17.0D)
        );
    }

    private static VoxelShape shallowUpperOfframp() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -11.0D, -1.12D, 11.25D, -2.5D, 17.159D,
                        -3.25D, 8.0D, 26.565D),
                rotatedXElement(5.0D, 10.0D, -0.014D, 11.0D, 11.5D, 17.945D,
                        10.75D, 8.0D, 26.565D),
                box(4.75D, -7.0006D, -15.82177D, 11.25D, 1.4994D, 0.17823D),
                box(4.75D, 0.0D, -2.5D, 11.25D, 1.5D, 0.179D),
                box(5.0D, 13.5D, -3.0D, 11.0D, 15.0D, 1.169D)
        );
        return addPosts(
                shape,
                new Post(-2.5D, 2.5D, 0.0D, 17.0D),
                new Post(5.5D, 10.5D, -4.0D, 13.0D),
                new Post(13.5D, 16.0D, -8.0D, 9.0D)
        );
    }

    private static VoxelShape steepRegular() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -5.5D, -2.814D, 11.25D, 0.25D, 19.813D,
                        0.75D, 8.0D, 45.0D),
                rotatedXElement(5.0D, 13.5D, -3.314D, 11.0D, 15.0D, 19.313D,
                        14.25D, 8.0D, 45.0D)
        );
        return addPosts(
                shape,
                new Post(0.0D, 2.5D, 5.5D, 25.5D),
                new Post(13.5D, 16.0D, -10.5D, 9.5D)
        );
    }

    private static VoxelShape steepOnramp() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -5.5D, -2.814D, 11.25D, 0.25D, 6.503D,
                        0.75D, 8.0D, 45.0D),
                rotatedXElement(5.0D, 13.5D, -3.314D, 11.0D, 15.0D, 8.323D,
                        14.25D, 8.0D, 45.0D),
                box(4.75D, 0.0D, 5.0D, 11.25D, 1.5D, 19.25D),
                box(5.0D, 13.5D, 7.703D, 11.0D, 15.0D, 19.0D)
        );
        return addPosts(
                shape,
                new Post(0.0D, 2.5D, 5.5D, 25.5D),
                new Post(5.5D, 10.5D, 0.0D, 17.5D),
                new Post(13.5D, 18.5D, 1.5D, 16.0D)
        );
    }

    private static VoxelShape steepOfframp() {
        VoxelShape shape = VoxelShapes.union(
                rotatedXElement(4.75D, -5.5D, 6.426D, 11.25D, 0.25D, 19.813D,
                        0.75D, 8.0D, 45.0D),
                rotatedXElement(5.0D, 13.5D, 7.686D, 11.0D, 15.0D, 19.313D,
                        14.25D, 8.0D, 45.0D),
                box(4.75D, 0.0D, -3.25D, 11.25D, 1.5D, 6.52D),
                box(5.0D, 13.5D, -3.0D, 11.0D, 15.0D, 8.307D)
        );
        return addPosts(
                shape,
                new Post(-2.5D, 2.5D, 1.5D, 16.0D),
                new Post(5.5D, 10.5D, -2.5D, 16.0D),
                new Post(13.5D, 16.0D, -10.5D, 9.5D)
        );
    }

    private static VoxelShape addPosts(VoxelShape shape, Post... posts) {
        VoxelShape result = shape;
        for (Post post : posts) {
            result = VoxelShapes.union(
                    result,
                    box(5.5D, post.minY(), post.minZ(), 10.5D, post.maxY(), post.maxZ())
            );
        }
        return result;
    }

    private static VoxelShape rotatedXElement(double minX,
                                               double minY,
                                               double minZ,
                                               double maxX,
                                               double maxY,
                                               double maxZ,
                                               double originY,
                                               double originZ,
                                               double angleDegrees) {
        return rotatedXElement(minX, minY, minZ, maxX, maxY, maxZ,
                originY, originZ, angleDegrees, 0, 0);
    }

    private static VoxelShape rotatedXElement(double minX, double minY, double minZ,
                                               double maxX, double maxY, double maxZ,
                                               double originY, double originZ, double angleDegrees,
                                               double startShiftZ, double endShiftZ) {
        VoxelShape shape = VoxelShapes.empty();
        double sliceDepth = (maxZ - minZ) / SLOPE_SLICES;
        double radians = Math.toRadians(angleDegrees);
        double cosine = Math.cos(radians);
        double sine = Math.sin(radians);
        for (int slice = 0; slice < SLOPE_SLICES; slice++) {
            double sliceMinZ = minZ + sliceDepth * slice;
            double sliceMaxZ = slice == SLOPE_SLICES - 1
                    ? maxZ
                    : sliceMinZ + sliceDepth;
            double transformedMinY = Double.POSITIVE_INFINITY;
            double transformedMinZ = Double.POSITIVE_INFINITY;
            double transformedMaxY = Double.NEGATIVE_INFINITY;
            double transformedMaxZ = Double.NEGATIVE_INFINITY;
            for (double y : new double[]{minY, maxY}) {
                for (double z : new double[]{sliceMinZ, sliceMaxZ}) {
                    double localY = y - originY;
                    double localZ = z - originZ;
                    double transformedY = localY * cosine - localZ * sine + originY;
                    double transformedZ = localY * sine + localZ * cosine + originZ;
                    transformedZ += startShiftZ + (endShiftZ - startShiftZ) * (z - minZ) / (maxZ - minZ);
                    transformedMinY = Math.min(transformedMinY, transformedY);
                    transformedMinZ = Math.min(transformedMinZ, transformedZ);
                    transformedMaxY = Math.max(transformedMaxY, transformedY);
                    transformedMaxZ = Math.max(transformedMaxZ, transformedZ);
                }
            }
            shape = VoxelShapes.union(
                    shape,
                    box(minX, transformedMinY, transformedMinZ,
                            maxX, transformedMaxY, transformedMaxZ)
            );
        }
        return shape;
    }

    private static VoxelShape rotateNorthTo(VoxelShape shape, Direction direction) {
        int turns = switch (direction) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        VoxelShape result = shape;
        for (int turn = 0; turn < turns; turn++) {
            VoxelShape current = result;
            VoxelShape[] rotated = {VoxelShapes.empty()};
            current.forEachBox((minX, minY, minZ, maxX, maxY, maxZ) ->
                    rotated[0] = VoxelShapes.union(
                            rotated[0],
                            VoxelShapes.cuboid(
                                    1.0D - maxZ,
                                    minY,
                                    minX,
                                    1.0D - minZ,
                                    maxY,
                                    maxX
                            )
                    ));
            result = rotated[0];
        }
        return result;
    }

    private static VoxelShape box(double minX,
                                  double minY,
                                  double minZ,
                                  double maxX,
                                  double maxY,
                                  double maxZ) {
        return VoxelShapes.cuboid(
                minX / 16.0D,
                minY / 16.0D,
                minZ / 16.0D,
                maxX / 16.0D,
                maxY / 16.0D,
                maxZ / 16.0D
        );
    }

    private record Post(double minZ, double maxZ, double minY, double maxY) {
    }

    private record ShapeKey(GeorgianWallSlopeResolver.Mode mode, int flatArmMask, int columns, boolean pier, GeorgianWallPierFooting footing) {
    }

    private record FootingKey(GeorgianWallPierFooting footing, int rise) {}

    private record BaseKey(GeorgianWallSlopeResolver.Mode mode, boolean junction) {
    }

    private record LevelArm(Direction direction, boolean diagonal, int rise) {
    }

    private record NorthShapeKey(GeorgianWallSlopeResolver.Part part,
                                 GeorgianWallSlopeResolver.Profile profile,
                                 GeorgianWallSlopeResolver.Variant variant, boolean junction) {
    }
}
