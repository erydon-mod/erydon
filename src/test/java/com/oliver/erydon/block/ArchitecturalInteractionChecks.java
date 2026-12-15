package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.RaycastContext;

import java.util.Map;

/** Directional hits, missing cells, and broad-phase movement around authored architecture. */
final class ArchitecturalInteractionChecks {
    private static final BlockPos ORIGIN = BlockPos.ORIGIN;
    private ArchitecturalInteractionChecks() { }

    static void run() {
        var marker = new MarkerEntity(EntityType.MARKER, null);
        var sash = new WindowFrenchGeorgianBlock(Block.Settings.copy(Blocks.STONE).nonOpaque().dynamicBounds())
                .getDefaultState()
                .with(WindowFrenchGeorgianBlock.FACING, Direction.NORTH).with(WindowFrenchGeorgianBlock.OPEN, true)
                .with(WindowFrenchGeorgianBlock.HINGE, net.minecraft.block.enums.DoorHinge.LEFT);
        var windowView = CopingPlacementLaunchProbe.view(Map.of(ORIGIN, sash, ORIGIN.up(), sash, ORIGIN.down(), sash));
        require(WindowFrenchGeorgianBlock.layout(sash, windowView, ORIGIN).equals(
                WindowFrenchGeorgianBlock.layout(WindowFrenchGeorgianBlock.Piece.LOWER_SINGLE, false)),
                "French passage should be a lower sash with no sill");
        var leaf = windowView.raycast(new RaycastContext(new Vec3d(.5, .5, .8), new Vec3d(1.2, .5, .8),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        require(leaf.getType() == HitResult.Type.BLOCK && leaf.getSide() == Direction.WEST
                && Math.abs(leaf.getPos().x - .875) < 1e-7, "French sash did not report its open leaf face");
        var open = windowView.raycast(new RaycastContext(new Vec3d(.5,.5,1.2), new Vec3d(.5,.5,-.2),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        require(open.getType() == HitResult.Type.MISS, "French passage intercepted the crosshair");
        var sill = new WindowArchBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState()
                .with(WindowArchBlock.PIECE, WindowArchBlock.Piece.LOWER_GLASS).with(WindowArchBlock.FACING, Direction.NORTH)
                .with(WindowArchBlock.OPEN, true).with(WindowArchBlock.SILL, true).with(WindowArchBlock.SILL_ENABLED, true);
        windowView = CopingPlacementLaunchProbe.view(Map.of(ORIGIN, sill));
        var sillHit = windowView.raycast(new RaycastContext(new Vec3d(.5, .4, 1.001), new Vec3d(.5, 0, 1.001),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        require(sillHit.getType() == HitResult.Type.BLOCK && sillHit.getSide() == Direction.UP
                && sillHit.getBlockPos().equals(ORIGIN), "Arch window sill missed its projecting top face");
        var column = Registries.BLOCK.get(new Identifier("erydon", "control_probe_column_square")).getDefaultState()
                .with(ColumnBlock.PART, ColumnBlock.ColumnPart.PLINTH);
        Vec3d above = new Vec3d(-.08, 1.5, .51), below = new Vec3d(-.08, -.5, .51);
        for (var orientation : ColumnBlock.Orientation.values()) {
            var state = column.with(ColumnBlock.BASE_ORIENTATION, orientation);
            var view = CopingPlacementLaunchProbe.view(Map.of(ORIGIN, state));
            var hit = view.raycast(new RaycastContext(above, below, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, marker));
            boolean diagonal = orientation == ColumnBlock.Orientation.DIAGONAL;
            require((hit.getType() == HitResult.Type.BLOCK) == diagonal, "Wrong rotated plinth hit " + orientation);
            if (diagonal) require(hit.getBlockPos().equals(ORIGIN), "Projecting column selected the air cell");
            require(CorniceCollisionLaunchChecks.collisionOwners(Map.of(ORIGIN, state),
                    new Box(-.081, .02, .50, -.079, .04, .52)).contains(ORIGIN) == diagonal, "Wrong plinth movement");
        }
        var large = new DoubleCircularColumnBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState();
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
            var cell = large.with(DoubleCircularColumnBlock.X, x).with(DoubleCircularColumnBlock.Z, z);
            double cornerX = x == 0 ? .02 : .98, cornerZ = z == 0 ? .02 : .98;
            var cap = cell.with(DoubleCircularColumnBlock.SECTION, DoubleCircularColumnBlock.Section.CAPITAL_UPPER);
            require(contains(cap, cornerX, .96, cornerZ), "Capital top corner missing");
            var view = CopingPlacementLaunchProbe.view(Map.of(ORIGIN, cap));
            var hit = view.raycast(new RaycastContext(new Vec3d(cornerX, 1.2, cornerZ), new Vec3d(cornerX, .9, cornerZ),
                    RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
            require(hit.getType() == HitResult.Type.BLOCK && hit.getSide() == Direction.UP
                            && cap.getRaycastShape(view, ORIGIN).isEmpty(), "Large capital replaced its clicked top face");
            require(!contains(cap.with(ColumnBlock.CAPITAL, ColumnBlock.CapitalStyle.NONE), cornerX, .96, cornerZ),
                    "Bare large capital retained its head");
            var base = cell.with(DoubleCircularColumnBlock.SECTION, DoubleCircularColumnBlock.Section.BASE_LOWER);
            require(contains(base, cornerX, .02, cornerZ)
                            && !contains(base.with(ColumnBlock.BASE, ColumnBlock.BaseStyle.NARROW), cornerX, .02, cornerZ),
                    "Large narrow base retained the full plinth");
            require(contains(cell, x == 0 ? .999 : .001, .5, z == 0 ? .999 : .001),
                    "Missing support on the centre seam of a lone quadrant");
        }
        var georgian = new SurroundBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState()
                .with(SurroundBlock.FACING, Direction.NORTH);
        for (var section : new SurroundBlock.Section[]{
                SurroundBlock.Section.PLINTH_HEARTH_STUB_LH, SurroundBlock.Section.PLINTH_HEARTH_STUB_RH}) {
            var state = georgian.with(SurroundBlock.SECTION, section);
            require(contains(state, 1.5/16, .6/16, 8.7/16) && contains(state, 14.5/16, .6/16, 8.7/16),
                    "Georgian hearth stub lost the opposite end of its authored shelf");
        }
        for (String style : new String[]{"byzantine", "gothic_ornate"}) {
            var surround = Registry.register(Registries.BLOCK, new Identifier("erydon", "probe_surround_" + style),
                    new HandedSurroundBlock(Block.Settings.copy(Blocks.STONE)));
            for (Direction facing : Direction.Type.HORIZONTAL) {
                double x = style.equals("byzantine") ? 2.1/16 : 1.1/16, z = 1.1/16;
                for (Direction d = Direction.NORTH; d != facing; d = d.rotateYClockwise()) {
                    double nextX = 1-z; z = x; x = nextX;
                }
                var state = surround.getDefaultState().with(SurroundBlock.FACING, facing);
                require(!contains(state.with(SurroundBlock.SECTION, SurroundBlock.Section.SHAFT_LH), x, .50625, z)
                                && contains(state.with(SurroundBlock.SECTION, SurroundBlock.Section.SHAFT_RH), x, .50625, z),
                        "Handed jamb switched or lost its offset " + style + "/" + facing);
            }
        }
        for (boolean gothic : new boolean[]{false, true}) {
            var block = gothic ? new ArchGothicBlock(Block.Settings.copy(Blocks.STONE))
                    : new ArchModernBlock(Block.Settings.copy(Blocks.STONE));
            double x = (gothic ? 11.75 : 13.25) / 16, y = (gothic ? 9.75 : 7.75) / 16;
            for (Direction facing : Direction.Type.HORIZONTAL) for (boolean reflected : new boolean[]{false, true}) {
                var state = block.getDefaultState().with(ArchRomanesqueBlock.ARRANGEMENT, ArchRomanesqueBlock.Arrangement.TOP_LARGE)
                        .with(ArchRomanesqueBlock.FACING, facing).with(ArchRomanesqueBlock.REFLECTED, reflected);
                Vec3d from = rotateFromNorth(new Vec3d(reflected ? 1-x : x, y, -1), facing);
                Vec3d to = rotateFromNorth(new Vec3d(reflected ? 1-x : x, y, 2), facing);
                var view = CopingPlacementLaunchProbe.view(Map.of(ORIGIN, state));
                require(block.getCullingShape(state, view, ORIGIN).raycast(from, to, ORIGIN) != null,
                        "Former crown culling profile unexpectedly changed");
                var through = view.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.OUTLINE,
                        RaycastContext.FluidHandling.NONE, marker));
                require(through.getType() == HitResult.Type.MISS
                                && state.getCollisionShape(view, ORIGIN).raycast(from, to, ORIGIN) == null,
                        "Arch aperture retained an axis-aligned corner between its rotated stones");
            }
        }
        var arch = new ArchRomanesqueBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState()
                .with(ArchRomanesqueBlock.FACING, Direction.NORTH)
                .with(ArchRomanesqueBlock.ARRANGEMENT, ArchRomanesqueBlock.Arrangement.TRIPLE_ROW2_R_COLUMN);
        require(contains(arch, 1.01, -.1, 1.016), "Authored right Romanesque projection missing");
        var archCell = Map.of(ORIGIN, arch);
        var archHit = CopingPlacementLaunchProbe.view(archCell).raycast(new RaycastContext(
                new Vec3d(1.01, -.1, 1.5), new Vec3d(1.01, -.1, 1.01),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        require(archHit.getType() == HitResult.Type.BLOCK && archHit.getBlockPos().equals(ORIGIN), "Romanesque owner missed");
        require(CorniceCollisionLaunchChecks.collisionOwners(archCell,
                new Box(1.005,-.11,1.01,1.012,-.09,1.02)).contains(ORIGIN), "Movement crossed lower Romanesque projection");
        for (var profile : AlcoveBlock.GeometryProfile.values()) {
            var alcove = new AlcoveBlock(Block.Settings.copy(Blocks.STONE), 3, profile);
            var center = alcove.getDefaultState().with(AlcoveBlock.PART, AlcoveBlock.AlcovePart.MIDDLE)
                    .with(AlcoveBlock.SPAN, AlcoveBlock.AlcoveSpan.TRIPLE_CENTER).with(AlcoveBlock.FACING, Direction.SOUTH);
            require(contains(center, .5, .5, .06) && !contains(center, .5, .5, .413),
                    "Partial alcove back or opening wrong for " + profile);
            require(!contains(center, -.95, .5, .5) && !contains(center, 1.98, .5, .5),
                    "An isolated middle alcove generated its missing outer jambs");
            if (profile == AlcoveBlock.GeometryProfile.GEORGIAN) {
                var left = center.with(AlcoveBlock.PART, AlcoveBlock.AlcovePart.TOP).with(AlcoveBlock.SPAN, AlcoveBlock.AlcoveSpan.LEFT);
                var corner = new Box(1.002, 1.075, 1.02, 1.004, 1.08, 1.03);
                require(CorniceCollisionLaunchChecks.collisionOwners(Map.of(ORIGIN, left), corner).contains(ORIGIN),
                        "Movement crossed the three-axis crest");
                var view = CopingPlacementLaunchProbe.view(Map.of(ORIGIN, left));
                var hit = view.raycast(new RaycastContext(new Vec3d(1.003, 1.075, 1.5), new Vec3d(1.003, 1.075, 1.01),
                        RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
                require(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(ORIGIN),
                        "Picking missed the crest from outside all three owning coordinates");
            }
        }
        System.out.println("ERYDON_ARCHITECTURAL_INTERACTION_OK columns=single,large alcoves=all surrounds=bothHanded allFacings=true");
    }

    private static boolean contains(BlockState state, double x, double y, double z) {
        var shape = state.getBlock().getCollisionShape(state, EmptyBlockView.INSTANCE, ORIGIN, ShapeContext.absent());
        return shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(x, y, z));
    }

    private static Vec3d rotateFromNorth(Vec3d p, Direction facing) {
        for (Direction d = Direction.NORTH; d != facing; d = d.rotateYClockwise()) {
            p = new Vec3d(1-p.z, p.y, p.x);
        }
        return p;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
