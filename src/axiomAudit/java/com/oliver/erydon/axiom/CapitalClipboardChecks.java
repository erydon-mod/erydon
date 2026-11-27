package com.oliver.erydon.axiom;

import com.moulberry.axiom.render.regions.ChunkedBlockRegion;
import com.oliver.daedalon.block.CapitalBlock;
import com.oliver.daedalon.block.CapitalPartBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** All editor axes, quarter turns and mirrors of a whole capital, with adjacent and partial-copy controls. */
final class CapitalClipboardChecks {
    private CapitalClipboardChecks() {}

    static int check(AuditAssemblies fixture, Consumer<String> problem) {
        var region = new ChunkedBlockRegion();
        var isolated = new ChunkedBlockRegion();
        var capital = fixture.states.get(fixture.capital);
        var helper = (CapitalPartBlock) fixture.states.get(fixture.capital.up()).getBlock();
        List<BlockPos> anchors = List.of(new BlockPos(-3,2,-1),new BlockPos(-1,2,-1));
        for (var anchor : anchors) for (int y=0; y<2; y++) for (int x=0; x<2; x++) for (int z=0; z<2; z++) {
            var offset = new BlockPos(x,y,z);
            var state = fixture.states.get(fixture.capital.add(offset));
            region.addBlock(anchor.add(offset),state);
        }
        isolated.addBlock(anchors.get(0),capital);
        isolated.addBlock(anchors.get(0).up(),helper.stateForOffset(0,1,0));
        int checked = 0;
        for (var axis : Direction.Axis.values()) for (int turns=0; turns<4; turns++) {
            var transformed = turns==0 ? region.flip(axis) : region.rotate(axis,turns);
            // The two original cubes touch. The output must contain two disjoint complete canonical assemblies.
            var found = new ArrayList<BlockPos>();
            transformed.forEachEntry((x,y,z,s) -> {
                if (s.getBlock() instanceof CapitalBlock) found.add(new BlockPos(x,y,z));
            });
            if (found.size()!=2 || transformed.count()!=16) problem.accept("capital region count after " + axis + "/" + turns);
            for (var anchor : found) for (int y=0; y<2; y++) for (int x=0; x<2; x++) for (int z=0; z<2; z++) {
                if (x+y+z==0) continue;
                var p=anchor.add(x,y,z);
                var s=transformed.getBlockStateOrNull(p.getX(),p.getY(),p.getZ());
                if (s==null || !CapitalPartBlock.isOwnedBy(s,p,anchor))
                    problem.accept("capital helper overshot footprint on " + axis + "/" + turns + " at " + p.toShortString());
            }
            var partial = turns==0 ? isolated.flip(axis) : isolated.rotate(axis,turns);
            if (partial.count()!=2) problem.accept("incomplete selection gained cells on " + axis + "/" + turns);
            var owners = new int[]{0};
            partial.forEachEntry((x,y,z,s) -> { if (s.getBlock()==capital.getBlock()) owners[0]++; });
            if (owners[0]!=1) problem.accept("partial capital lost its original controller on " + axis + "/" + turns);
            checked++;
        }
        return checked;
    }
}
