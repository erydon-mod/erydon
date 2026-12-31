package com.oliver.erydon.block;

import com.oliver.erydon.block.CasementWindowBlock.Style;
import com.oliver.erydon.block.WindowArchBlock.Glass;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import com.oliver.erydon.client.model.CasementWindowRenderingChecks;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import static com.oliver.erydon.block.WindowGothicBlock.*;
import static com.oliver.erydon.block.WindowGothicLaunchChecks.contains;

public final class CasementWindowLaunchChecks {
    private CasementWindowLaunchChecks() {}

    public static void run() throws Exception {
        for (Style style : Style.values()) {
            var block = Registry.register(Registries.BLOCK, new Identifier("erydon", "test" + style.suffix),
                    new CasementWindowBlock(AbstractBlock.Settings.create().nonOpaque().dynamicBounds(), style));
            require(block.getStateManager().getStates().size() == 288, "Unexpected casement state count");
            checkSillOutlines(block);
            for (Direction face : Direction.Type.HORIZONTAL) {
                for (int width : new int[]{1, 2, 3, 4, 5}) {
                    var view = WindowFrenchGeorgianLaunchProbe.world();
                    var origin = new BlockPos(15, 63, 15);
                    Direction right = face.rotateYClockwise();
                    var state = block.getDefaultState().with(FACING, face);
                    for (int x = width-1; x >= 0; x--) for (int y = 0; y < 3; y++) {
                        var pos = origin.offset(right, x).up(y);
                        view.states.put(pos, state);
                        block.onPlaced(view, pos, state, null, ItemStack.EMPTY);
                    }
                    for (int x = 0; x < width; x++) {
                        var pos = origin.offset(right, x).up(2);
                        var head = view.getBlockState(pos);
                        require(layout(head, view, pos).top(), "Missing fixed head");
                        require(head.get(JOIN) == state.get(JOIN), "Placement changed a neighbouring hinge");
                        for (BlockMirror mirror : BlockMirror.values()) {
                            require(block.mirror(block.mirror(head, mirror), mirror) == head, "Unstable mirror");
                        }
                    }
                    view.states.put(origin, view.getBlockState(origin).with(OPEN, true)
                            .with(GLASS, Glass.TWO_WAY_REVERSED).with(SILL_SIDE, SillSide.INWARD));
                    var result = ClusterRecalcSafety.run(view, () -> block.recalcCluster(view, origin));
                    require(result.recalculated() && result.positions().size() == width*3, "Missed cluster cells");
                    for (var p : result.positions()) {
                        var s = view.getBlockState(p);
                        require(s.get(OPEN) && s.get(GLASS) == Glass.TWO_WAY_REVERSED
                                && s.get(SILL_SIDE) == SillSide.INWARD, "Lost a synchronised control");
                        require(s.get(JOIN) == state.get(JOIN), "Recalc regrouped independent columns");
                        var row = layout(s, view, p);
                        if (!row.top()) require((row.wing() == Wing.NONE) == (!p.equals(origin.up(p.getY()-63))
                                        && !p.equals(origin.offset(right, width-1).up(p.getY()-63))),
                                "Only outer casements should remain in an open run");
                    }
                    if (width == 2 && style == Style.BYZANTINE) {
                        var shortColumn = origin.offset(right).up();
                        view.states.remove(shortColumn.up());
                        for (var pos : new BlockPos[]{origin.up(2), shortColumn})
                            require(layout(view.getBlockState(pos), view, pos).top(), "Missing stepped fan");
                    }
                }
            }
            CasementWindowRenderingChecks.run(block);
        }
        System.out.println("ERYDON_CASEMENTS_OK styles=3 states=864 facings=4 widths=1..5 glazing=crystal sillOutlines=raised");
    }

    private static void checkSillOutlines(CasementWindowBlock block) throws Exception {
        var view = WindowFrenchGeorgianLaunchProbe.world();
        var pos = new BlockPos(15, 64, 15);
        var context = ShapeContext.absent();
        double reach = switch (block.style()) {
            case MODERN -> 2.27;
            case ROMANESQUE -> 2.40;
            case BYZANTINE -> 2.29;
        };
        for (var state : block.getStateManager().getStates()) {
            if (state.get(GLASS) != Glass.NORMAL) continue;
            var face = state.get(FACING);
            var turn = secondaryFacing(state);
            // Isolated head, bottom leaf, open centre or post, and middle row.
            for (int row = 0; row < 4; row++) {
                view.states.clear();
                view.states.put(pos, state);
                if (row > 0) view.states.put(pos.up(), state);
                if (row == 2) {
                    view.states.put(pos.offset(face.rotateYClockwise()), state);
                    view.states.put(pos.offset(face.rotateYCounterclockwise()), state);
                }
                if (row == 3) view.states.put(pos.down(), state);
                var outline = block.getOutlineShape(state, view, pos, context);
                var collision = block.getCollisionShape(state, view, pos, context);
                require(outline == block.getOutlineShape(state, view, pos, context), "Rebuilt a casement outline");
                for (var arm : new Direction[]{face, turn}) {
                    if (arm == null) continue;
                    for (var side : new SillSide[]{SillSide.INWARD, SillSide.OUTWARD}) {
                        boolean shown = row != 3 && state.get(SILL_SIDE) == side;
                        double end = side == SillSide.INWARD ? 4+reach : -reach;
                        double step = side == SillSide.INWARD ? .005 : -.005;
                        require(contains(outline, arm, 8, .01, end-step) == shown
                                        && contains(outline, arm, 8, 1.49, end-step) == shown,
                                "Wrong casement nose position " + state);
                        require(!contains(outline, arm, 8, .5, end+step)
                                        && !contains(outline, arm, 8, -.01, end-step)
                                        && !contains(outline, arm, 8, 1.51, end-step),
                                "Casement outline extends beyond the sill");
                        require(!contains(collision, arm, 8, .5, end-step), "Sill projection changed collision");
                    }
                }
            }
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
