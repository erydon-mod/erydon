package com.oliver.erydon.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.*;

/** Stepped collision and picking for Georgian flights, landings and column ends. */
final class GeorgianWallInteractionShapes {
    // Keys describe the resolved placement. A change of supporting terrain,
    // grade, arms or pier selects a new entry, independently of finish or world.
    private static final LoadingCache<ShapeKey, VoxelShape> SHAPES = CacheBuilder.newBuilder()
            .maximumSize(1024).build(CacheLoader.from(GeorgianWallInteractionShapes::railShape));
    private GeorgianWallInteractionShapes() { }

    private record ShapeKey(Mode mode, int flatArmMask, int columns, int closed, int oblique,
                            boolean pier, GeorgianWallPierFooting footing) {}

    static VoxelShape shapeFor(Mode mode, int flatArmMask) {
        return shapeFor(mode, flatArmMask, false);
    }

    static VoxelShape shapeFor(Mode mode, int flatArmMask, boolean pier) {
        return shapeFor(mode, flatArmMask, pier, GeorgianWallPierFooting.FLAT);
    }

    static VoxelShape shapeFor(Mode mode, int flatArmMask, boolean pier, GeorgianWallPierFooting footing) {
        return shapeFor(mode, flatArmMask, 0, pier, footing);
    }

    static VoxelShape shapeFor(Mode mode, int flatArmMask, int columns, boolean pier, GeorgianWallPierFooting footing) {
        return shapeFor(mode, flatArmMask, columns, 0, pier, footing);
    }

    static VoxelShape shapeFor(Mode mode, int flatArmMask, int columns, int closed,
                               boolean pier, GeorgianWallPierFooting footing) {
        return shapeFor(mode, flatArmMask, columns, closed, 0, pier, footing);
    }

    static VoxelShape shapeFor(Mode mode, int flatArmMask, int columns, int closed, int oblique,
                               boolean pier, GeorgianWallPierFooting footing) {
        if (!mode.isSlope()) return VoxelShapes.empty();
        return SHAPES.getUnchecked(new ShapeKey(mode, flatArmMask, columns, closed, oblique, pier, footing));
    }

    private static VoxelShape railShape(ShapeKey key) {
        var shape = new GeorgianWallShapeBuilder();
        Mode mode = key.mode();
        int rise = GeorgianWallJunction.centreRise(mode);
        int landingArms = key.flatArmMask() & ~key.columns();
        int landings = 0;
        boolean unbranched = key.flatArmMask() == 0 && key.oblique() == 0;
        boolean straightExit = key.oblique() == 0
                && GeorgianWallJunction.straightShallowExit(mode, key.flatArmMask(), key.columns(), key.pier());
        int floor = rise;
        double capLift = 0;
        boolean through = !mode.isJunction() && mode.variant() == Variant.REGULAR;
        if (through) {
            // Both support edges and the top rail meet at the same grade.
            // Shallow lower runs from 0 to 8, upper from -8 to 0.
            int delta = mode.profile() == Profile.STEEP_45 ? 8 : 4;
            floor -= 8;
            shape.incline(mode.uphill(), rise, rise + delta, floor, key.closed(),
                    !key.pier() && mode.profile() == Profile.STEEP_45);
            shape.incline(mode.uphill().getOpposite(), rise, rise - delta, floor, key.closed(), false);
            capLift = .75 * delta;
        } else if (mode.isJunction()) {
            for (Direction outward : Direction.Type.HORIZONTAL) {
                Mode flight = mode.flight(outward);
                if (!flight.isSlope()) continue;
                if (!GeorgianWallJunction.hasUphillIncline(flight)) floor = -8;
                if (GeorgianWallJunction.hasShallowLandingFiller(flight, landingArms)) {
                    landings |= GeorgianWallJunction.bit(flight.uphill());
                }
            }
            for (Direction outward : Direction.Type.HORIZONTAL) {
                Mode flight = mode.flight(outward);
                if (flight.isSlope()) {
                    capLift = Math.max(capLift, endpoint(shape, flight, rise, floor, false, key));
                }
            }
        } else {
            boolean low = GeorgianWallJunction.hasUphillIncline(mode);
            if (straightExit) rise = low ? 4 : -4;
            floor = low ? 0 : rise - 8;
            if (GeorgianWallJunction.hasShallowLandingFiller(mode, landingArms)) {
                landings = GeorgianWallJunction.bit(mode.uphill());
            }
            capLift = endpoint(shape, mode, rise, floor, unbranched && !key.pier(), key);
        }

        if (key.pier()) {
            // A rising rail must seat in the side of the pier below its lid.
            if (mode.isJunction() && landings != 0 && key.footing().equals(GeorgianWallPierFooting.FLAT)) {
                shape.sharedLandingBase();
            }
            shape.pier(rise, capLift, key.footing());
        } else {
            boolean continuous = straightExit || (through && unbranched);
            double pitch = mode.profile() == Profile.SHALLOW_27 ? .5 : 1;
            shape.centre(rise, !through && !straightExit, continuous ? pitch : 0);
        }
        // Only the flight carries the foundation around a bend. The level
        // courses have their own bed, continuous with the paving or filler.
        int axis = mode.isJunction() ? 0 : GeorgianWallJunction.bit(mode.uphill())
                | GeorgianWallJunction.bit(mode.uphill().getOpposite());
        if (rise == 0 && ((key.flatArmMask() & ~axis) != 0 || key.oblique() != 0)) {
            floor = landings == 0 ? 0 : -7;
        }
        for (Direction side : Direction.Type.HORIZONTAL) {
            int bit = GeorgianWallJunction.bit(side);
            if ((key.flatArmMask() & bit) != 0) shape.levelArm(side, false, rise, floor, 0, key.columns(), landings);
            if ((key.flatArmMask() & GeorgianWallJunction.diagonalBit(side)) != 0) {
                shape.levelArm(side, true, rise, floor, 0, 0, 0);
            }
        }
        shape.obliques(key.oblique());
        return shape.bake();
    }

    private static int endpoint(GeorgianWallShapeBuilder shape, Mode flight, int rise, int floor,
                                boolean terminal, ShapeKey key) {
        boolean rising = GeorgianWallJunction.hasUphillIncline(flight);
        Direction outward = rising ? flight.uphill() : flight.uphill().getOpposite();
        // Continue the shallow grade into the pier, leaving its pedestal and the
        // level branches at the landing height. Only the rising side lifts the cap.
        boolean graded = key.pier() && flight.profile() == Profile.SHALLOW_27;
        int start = graded ? (rising ? 4 : -4) : rise;
        shape.incline(outward, start, rising ? 8 : -8, floor, key.closed(), false);
        if (terminal) shape.terminal(outward.getOpposite(), floor);
        return rising ? (graded ? 7 : 6) : 0;
    }
}
