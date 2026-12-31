package com.oliver.erydon.client.model;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.oliver.erydon.block.DiagonalWallBlock;
import com.oliver.erydon.block.GeorgianWallJunction;
import com.oliver.erydon.block.GeorgianWallOblique;
import com.oliver.erydon.block.GeorgianWallPierFooting;
import com.oliver.erydon.block.GeorgianWallSlopeResolver;
import com.oliver.erydon.client.model.GeorgianWallMesh.Footing;
import com.oliver.erydon.client.model.GeorgianWallMesh.Layout;
import com.oliver.erydon.client.model.GeorgianWallSlopeGeometry.PreparedArm;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;

/** One cache per resource reload for all finishes. Only immutable local positions and face
 * directions are shared. Neighbour changes select a different layout on the next chunk build. */
final class GeorgianWallRenderMeshes {
    private final LoadingCache<Layout, PreparedArm> meshes = CacheBuilder.newBuilder()
            .maximumWeight(192_000)
            .weigher((Layout layout, PreparedArm mesh) -> mesh.faces().length)
            .build(CacheLoader.from(GeorgianWallSlopeGeometry::prepareMesh));

    PreparedArm get(Layout layout) {
        return meshes.getUnchecked(layout);
    }

    PreparedArm resolve(BlockRenderView view, BlockState state, BlockPos pos) {
        int oblique = GeorgianWallOblique.visibleMask(view, pos, state);
        var mode = GeorgianWallSlopeResolver.resolve(view, state, pos);
        if (!mode.isSlope()) {
            var ends = GeorgianWallJunction.flatEnds(view, pos, state);
            return get(new Layout(GeorgianWallJunction.flatArms(state) & ~ends.foreign(), oblique, 0, 0, 0,
                    ends.columns(), ends.rails(), 0, 0, DiagonalWallBlock.isPierSection(state), Footing.FLAT, 0, ends.pairedPiers()));
        }
        var joins = GeorgianWallJunction.slopeArms(view, pos, state, mode);
        boolean pier = joins.rails() != 0 && GeorgianWallJunction.hasPier(state, mode);
        var terrain = pier ? GeorgianWallPierFooting.at(view, pos, mode) : GeorgianWallPierFooting.FLAT;
        return get(incline(mode, joins, oblique, GeorgianWallJunction.closedFlightEnds(view, pos, mode, state), pier, terrain));
    }

    static Layout incline(GeorgianWallSlopeResolver.Mode mode, GeorgianWallJunction.Arms joins,
                          int oblique, int closed, boolean pier, GeorgianWallPierFooting terrain) {
        int up = 0, down = 0, landing = 0, shallow = 0;
        int rise = GeorgianWallJunction.centreRise(mode);
        int level = joins.rails();
        if (mode.isJunction()) {
            for (Direction side : Direction.Type.HORIZONTAL) {
                var flight = mode.flight(side);
                if (!flight.isSlope()) continue;
                if (pier && flight.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27) {
                    shallow |= GeorgianWallJunction.bit(side);
                }
                if (flight.uphill() == side) up |= GeorgianWallJunction.bit(side);
                else down |= GeorgianWallJunction.bit(side);
                if (GeorgianWallJunction.hasShallowLandingFiller(flight, level & ~joins.columns())) {
                    landing |= GeorgianWallJunction.bit(flight.uphill());
                }
            }
        } else {
            int ahead = GeorgianWallJunction.bit(mode.uphill());
            int behind = GeorgianWallJunction.bit(mode.uphill().getOpposite());
            if (GeorgianWallJunction.hasUphillIncline(mode)) up = ahead;
            if (GeorgianWallJunction.hasDownhillIncline(mode)) down = behind;
            if (pier && rise == 0 && mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27) {
                shallow = up | down;
            }
            if (GeorgianWallJunction.hasShallowLandingFiller(mode, level & ~joins.columns())) landing = ahead;
            // A shallow regular piece has one end at the owner's level. It still
            // belongs to the flight and must carry its foundation to the seam.
            if (rise != 0) level |= ahead | behind;
        }
        int deep = up | down;
        if (rise != 0) deep |= GeorgianWallJunction.bit(mode.uphill()) | GeorgianWallJunction.bit(mode.uphill().getOpposite());
        if (oblique == 0 && GeorgianWallJunction.straightShallowExit(mode, level, joins.columns(), pier)) {
            rise = up != 0 ? 4 : -4;
        }
        return new Layout(level, oblique, up, down, deep, joins.columns(), closed, landing, rise, pier, seat(terrain), shallow);
    }

    private static Footing seat(GeorgianWallPierFooting terrain) {
        if (terrain == GeorgianWallPierFooting.FLAT) return Footing.FLAT;
        float lo = (float) ((8 - GeorgianWallMesh.FOOT) / 16);
        float hi = 1 - lo;
        return new Footing(16 * terrain.height(lo, hi), 16 * terrain.height(hi, hi),
                16 * terrain.height(hi, lo), 16 * terrain.height(lo, lo), 16 * terrain.height(.5F, .5F));
    }
}
