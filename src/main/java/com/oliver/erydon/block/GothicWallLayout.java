package com.oliver.erydon.block;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;
import java.util.List;

import static com.oliver.erydon.block.GeorgianWallJunction.*;

/** One independent socket per rail. Reuse the live Georgian route, including handoffs,
 * column ends, the two hands of a 2:1 turn and the actual support under a landing. */
public record GothicWallLayout(boolean pier, int rise, GeorgianWallPierFooting footing, List<Arm> arms) {
    private static final LoadingCache<GothicWallLayout, VoxelShape> SHAPES = CacheBuilder.newBuilder()
            .maximumSize(256).build(CacheLoader.from(GothicWallLayout::createShape));

    /** End heights in sixteenths. dx and dz are the vector to the next wall centre. */
    public record Arm(int dx, int dz, int height, boolean column, int shift, boolean closed, int bottom,
                      boolean transition, boolean shallowPier) {
        public Arm(int dx, int dz, int height, boolean column, int shift, boolean closed, int bottom, boolean transition) {
            this(dx, dz, height, column, shift, closed, bottom, transition, false);
        }

        /** A shallow pier takes the raked socket four pixels above or below its level side. */
        public int start(int rise) { return shallowPier ? height / 2 : rise; }

        public Arm(int dx, int dz, int height, boolean column, int shift, boolean closed, int bottom) {
            this(dx, dz, height, column, shift, closed, bottom, false);
        }
        public Arm(int dx, int dz, int height, boolean column, int shift, boolean closed) {
            this(dx, dz, height, column, shift, closed, height == 0 ? 0 : height - 8);
        }
        public Arm(int dx, int dz, int height, boolean column, int shift) {
            this(dx, dz, height, column, shift, column);
        }
        public double angle() { return Math.atan2(dz, dx); }
        public double length() { return Math.sqrt(dx*dx + dz*dz) / 2 + (column ? COLUMN_REACH/16.0 : shift*.09); }
        public int bays() { return Math.abs(dx) + Math.abs(dz) > 2 ? 2 : 1; }
    }

    public static GothicWallLayout resolve(BlockView view, BlockState state, BlockPos pos) {
        var mode = GeorgianWallSlopeResolver.resolve(view, state, pos);
        int oblique = GeorgianWallOblique.visibleMask(view, pos, state);
        int rails, columns;
        int landing = 0;
        boolean pier;
        int rise = centreRise(mode);
        List<Arm> result = new ArrayList<>(4);
        if (mode.isSlope()) {
            var junction = slopeArms(view, pos, state, mode);
            rails = junction.rails();
            columns = junction.columns();
            pier = rails != 0 && hasPier(state, mode);
            if (mode.isJunction()) {
                for (Direction side : Direction.Type.HORIZONTAL) {
                    var flight = mode.flight(side);
                    if (!flight.isSlope()) continue;
                    int end = side == flight.uphill() ? 8 : -8;
                    result.add(new Arm(side.getOffsetX(), side.getOffsetZ(), end, false, 0, false, end-8, false,
                            pier && flight.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27));
                    if (hasShallowLandingFiller(flight, rails & ~columns)) landing |= bit(flight.uphill());
                }
            } else {
                boolean shallow = mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27;
                boolean through = mode.variant() == GeorgianWallSlopeResolver.Variant.REGULAR;
                boolean shallowPier = pier && shallow && rise == 0;
                if (through || hasUphillIncline(mode)) {
                    var uphill = GeorgianWallSlopeResolver.uphillNeighbourPos(pos, mode);
                    result.add(flight(view, uphill, mode.uphill(), shallow && rise < 0 ? 0 : 8, shallowPier));
                }
                if (through || hasDownhillIncline(mode)) {
                    var downhill = GeorgianWallSlopeResolver.downhillNeighbourPos(pos, mode);
                    result.add(flight(view, downhill, mode.uphill().getOpposite(), shallow && rise > 0 ? 0 : -8, shallowPier));
                }
                // A straight shallow exit can carry its 1:2 grade all the way
                // to the level seam. A corner or a column needs a level socket.
                if (!through && !pier) {
                    Direction flat = hasUphillIncline(mode) ? mode.uphill().getOpposite() : mode.uphill();
                    if (GeorgianWallSlopeResolver.isWall(view, pos.offset(flat), state)) rails |= bit(flat);
                    if (oblique == 0 && straightShallowExit(mode, rails, columns, pier)) {
                        rise = hasUphillIncline(mode) ? 4 : -4;
                    }
                }
                if (hasShallowLandingFiller(mode, rails & ~columns)) landing |= bit(mode.uphill());
            }
        } else {
            pier = DiagonalWallBlock.isPierSection(state);
            var ends = flatEnds(view, pos, state);
            rails = flatArms(state) & ~ends.foreign();
            columns = ends.columns();
        }
        boolean live = view != EmptyBlockView.INSTANCE
                && !(view instanceof ServerWorld sw && !sw.getServer().isOnThread());
        boolean localLanding = live && rails != 0 && landingEdge(view, pos, state);
        for (Direction side : Direction.Type.HORIZONTAL) {
            if ((rails & bit(side)) != 0) {
                boolean column = (columns & bit(side)) != 0;
                int shift = 0;
                boolean closed = column;
                boolean transition = false;
                int bottom = (landing & bit(side)) == 0 ? 0 : -7;
                // Split a two-block bay at the mullion (.59 from a pier, .41 from
                // the plain centre). Both owners compute the identical boundary.
                if (!column && live) {
                    BlockState next = GeorgianWallSlopeResolver.loadedState(view, pos.offset(side));
                    closed = !(next.getBlock() instanceof DiagonalWallBlock other && other.hasTracery());
                    if (!closed) {
                        transition = localLanding || landingEdge(view, pos.offset(side), state);
                        if (transition) bottom = Math.min(bottom, seamBed(view, pos, side, state));
                        if (!transition) {
                            shift = (DiagonalWallBlock.hasTallCardinal(state) ? 1 : 0)
                                    - (DiagonalWallBlock.hasTallCardinal(next) ? 1 : 0);
                        }
                    }
                }
                result.add(new Arm(side.getOffsetX(), side.getOffsetZ(), 0, column, shift, closed, bottom, transition));
            }
            if ((rails & diagonalBit(side)) != 0) {
                Direction right = side.rotateYClockwise();
                var diagonal = pos.offset(side).offset(right);
                boolean closed = live && !(GeorgianWallSlopeResolver.loadedState(view, diagonal).getBlock()
                        instanceof DiagonalWallBlock other && other.hasTracery());
                boolean transition = live && !closed && (localLanding || landingEdge(view, diagonal, state));
                result.add(new Arm(side.getOffsetX()+right.getOffsetX(), side.getOffsetZ()+right.getOffsetZ(),
                        0, false, 0, closed, 0, transition));
            }
        }
        for (int bits = oblique; bits != 0; bits &= bits-1) {
            var diagonal = GeorgianWallOblique.first(bits);
            result.add(new Arm(diagonal.dx, diagonal.dz, 0, false, 0));
        }
        return new GothicWallLayout(pier, rise, mode.isSlope() ? GeorgianWallPierFooting.at(view, pos, mode)
                : GeorgianWallPierFooting.FLAT, List.copyOf(result));
    }

    // A second slope resolution centred on the neighbour would read three
    // blocks away, outside Sodium's render slice. Each owner instead checks
    // the same immediate supports and grade changes on both sides of the seam.
    private static boolean landingEdge(BlockView view, BlockPos pos, BlockState state) {
        if (GeorgianWallSlopeResolver.partForSupport(view, pos.down()) == GeorgianWallSlopeResolver.Part.UPPER)
            return true;
        BlockPos.Mutable probe = new BlockPos.Mutable();
        for (Direction side : Direction.Type.HORIZONTAL) {
            if (GeorgianWallSlopeResolver.isWall(view, probe.set(pos).move(side).move(Direction.UP), state)) return true;
        }
        return false;
    }

    private static int seamBed(BlockView view, BlockPos pos, Direction side, BlockState state) {
        BlockPos near = pos.offset(side.getOpposite());
        BlockPos far = pos.offset(side, 2);
        if (GeorgianWallSlopeResolver.isWall(view, near.down(), state))
            return GeorgianWallSlopeResolver.isWall(view, far.up(), state) ? -8 : -7;
        if (GeorgianWallSlopeResolver.isWall(view, far.down(), state))
            return GeorgianWallSlopeResolver.isWall(view, near.up(), state) ? -8 : -7;
        return 0;
    }

    private static Arm flight(BlockView view, BlockPos next, Direction facing, int rise, boolean shallowPier) {
        BlockState neighbour = GeorgianWallSlopeResolver.loadedState(view, next);
        boolean open = neighbour.getBlock() instanceof DiagonalWallBlock wall && wall.hasTracery();
        int bottom = rise == 0 && open ? seamBed(view, next, facing.getOpposite(), neighbour) : rise - 8;
        return new Arm(facing.getOffsetX(), facing.getOffsetZ(), rise, false, 0, !open, bottom, false, shallowPier);
    }

    public boolean continuous() {
        if (pier || arms.size() != 2) return false;
        var a = arms.get(0);
        var b = arms.get(1);
        // A level web ends on a divided rose. A pitched web ends on a
        // plumb mullion. Give a change of section its own plain socket.
        return a.dx == -b.dx && a.dz == -b.dz && (a.height == rise) == (b.height == rise);
    }

    /** All arms meet a single foundation. A shallow entrance begins flush with
     * the level paving. A descending flight continues eight pixels under its sill. */
    public int floor() {
        int deep = 0;
        boolean down = false;
        for (var arm : arms) {
            if (arm.height() - arm.bottom() == 8) deep++;
            if (arm.height() < 0) down = true;
        }
        if (rise == 4 && deep == 1) return 0;
        return down || rise != 0 ? rise - 8 : rise;
    }

    /** The roof stays level above the highest inclined socket. */
    public double capLift() {
        if (continuous()) return 0;
        double lift = 0;
        for (var arm : arms) {
            int start = arm.start(rise);
            double grade = (arm.height - start) / 8.0;
            lift = Math.max(lift, (start-rise)/16.0 + grade * (pier ? .18 : .114));
        }
        return lift;
    }

    public VoxelShape shape() { return SHAPES.getUnchecked(this); }

    private VoxelShape createShape() {
        double base = rise / 16.0;
        var shape = VoxelShapes.empty();
        double floor = floor() / 16.0;
        if (!continuous()) {
            double r = pier ? .232 : .116;
            double bottom = Math.min(floor, footing.height(.5f, .5f));
            shape = VoxelShapes.cuboid(.5-r, bottom, .5-r, .5+r, base+.371, .5+r);
            r = pier ? .195 : .09;
            shape = VoxelShapes.union(shape, VoxelShapes.cuboid(.5-r,base+.371,.5-r,.5+r,base+capLift()+(pier?1.46:1.035),.5+r));
            if (pier) shape = VoxelShapes.union(shape, VoxelShapes.cuboid(.41,base+capLift()+1.46,.41,.59,base+capLift()+1.849,.59));
        }
        for (Arm arm : arms) {
            int steps = arm.height == rise && arm.dx*arm.dz == 0 ? 1 : arm.bays()*6;
            double scale = arm.length()/Math.hypot(arm.dx, arm.dz);
            double dx = arm.dx*scale, dz = arm.dz*scale;
            for (int i=0; i<steps; ++i) {
                double t = (i+.5)/steps;
                double x = .5 + dx*t, z = .5 + dz*t;
                double rx = Math.abs(dx)/(steps*2) + Math.abs(dz/arm.length())*.092;
                double rz = Math.abs(dz)/(steps*2) + Math.abs(dx/arm.length())*.092;
                int start = arm.start(rise);
                double y = (start + (arm.height-start)*t)/16;
                double dy = Math.abs(arm.height-start)/(32.0*steps);
                double bed = floor + (arm.bottom / 16.0 - floor)*t;
                double depth = Math.abs(arm.bottom / 16.0 - floor) / (2*steps);
                shape = VoxelShapes.union(shape, VoxelShapes.cuboid(x-rx,bed-depth,z-rz,x+rx,y+1+dy,z+rz));
            }
        }
        return shape;
    }
}
