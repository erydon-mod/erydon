package com.oliver.erydon.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.BlockView;
import net.minecraft.world.CollisionView;
import net.minecraft.world.border.WorldBorder;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import net.minecraft.block.enums.WallShape;
import net.minecraft.state.property.Properties;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;

/** Real engine collision and ray traversal of remote treads, gaps and the top landing. */
final class SpiralStairCollisionLaunchChecks {
    private static int states, transforms, samples, diagonal, gaps;
    private static Box diagonalQuery;
    private static VoxelShape diagonalShape;

    private SpiralStairCollisionLaunchChecks() { }

    static void run() {
        var block = new StairsSpiralLargeBlock(AbstractBlock.Settings.copy(Blocks.STONE));
        var other = new StairsSpiralLargeBlock(AbstractBlock.Settings.copy(Blocks.OAK_PLANKS));
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        other.getStateManager().getStates().forEach(BlockState::initShapeCache);
        for (BlockState state : block.getStateManager().getStates()) {
            VoxelShape outline = state.getOutlineShape(null, BlockPos.ORIGIN);
            VoxelShape collision = state.getCollisionShape(null, BlockPos.ORIGIN);
            require(state.getCullingShape(null, BlockPos.ORIGIN) == collision,
                    "Spiral culling must retain its original walkable shape");
            require(outline == state.getRaycastShape(null, BlockPos.ORIGIN), "Spiral raycast changed the approved outline");
            BlockState material = other.getDefaultState().with(StairsSpiralLargeBlock.FACING, state.get(StairsSpiralLargeBlock.FACING))
                    .with(StairsSpiralLargeBlock.PART, state.get(StairsSpiralLargeBlock.PART)).with(StairsSpiralLargeBlock.CAP, state.get(StairsSpiralLargeBlock.CAP));
            require(collision == material.getCollisionShape(null, BlockPos.ORIGIN) && outline == material.getOutlineShape(null, BlockPos.ORIGIN), "Spiral material lost its shared shape");
            for (BlockRotation rotation : BlockRotation.values()) for (BlockMirror mirror : BlockMirror.values()) {
                BlockState posed = state.rotate(rotation).mirror(mirror);
                require(posed.get(StairsSpiralLargeBlock.PART) == state.get(StairsSpiralLargeBlock.PART)
                                && posed.get(StairsSpiralLargeBlock.CAP) == state.get(StairsSpiralLargeBlock.CAP),
                        "Spiral transform changed published part/cap properties");
                require(posed.getRaycastShape(null, BlockPos.ORIGIN) == posed.getOutlineShape(null, BlockPos.ORIGIN),
                        "Rotated/mirrored targeting diverged from outline");
                transforms++;
            }
            for (BlockPos owner : new BlockPos[]{BlockPos.ORIGIN, new BlockPos(16, -2, 16), new BlockPos(-17, 3, -17)}) {
                Fixture fixture = new Fixture(Map.of(owner, state));
                VoxelShape worldShape = collision.offset(owner.getX(), owner.getY(), owner.getZ());
                for (Box box : collision.getBoundingBoxes()) {
                    Box query = around(owner, (box.minX + box.maxX) * .5, (box.minY + box.maxY) * .5, (box.minZ + box.maxZ) * .5);
                    requireCollision(fixture, owner, query, worldShape);
                    // The player's swept foot/body must also find the owner on an exposed tread.
                    double x = owner.getX() + (box.minX + box.maxX) * .5, z = owner.getZ() + (box.minZ + box.maxZ) * .5;
                    Box foot = new Box(x - .3, owner.getY() + box.maxY - .001, z - .3,
                            x + .3, owner.getY() + box.maxY + 1.8, z + .3);
                    requireCollision(fixture, owner, foot, worldShape);
                }
                for (double x : new double[]{-.75, -.25, .25, .75, 1.25, 1.75})
                    for (double z : new double[]{-.75, -.25, .25, .75, 1.25, 1.75})
                        for (double y : new double[]{.125, .375, .625, .875}) {
                            Box query = around(owner, x, y, z);
                            if (overlap(worldShape, query)) requireCollision(fixture, owner, query, worldShape);
                            else { require(owners(fixture, query).isEmpty(), "Spiral collision filled an outline gap"); gaps++; }
                        }
            }
            states++;
        }
        remotePicks(block);
        diagonalWallDiscovery();
        strictNonSpiralControl();
        ordinaryReadBudget();
        require(states == 32 && transforms == 384 && diagonal > 0 && gaps > 1000,
                "Incomplete spiral saved-state/transform/diagonal/gap coverage");
        System.out.println("ERYDON_SPIRAL_ENGINE_COLLISION_OK states=" + states + " transforms=" + transforms
                + " samples=" + samples + " diagonalPivotQueries=" + diagonal + " gapQueries=" + gaps
                + " collision=preserved cache=shared legacyParts=preserved negativeAndChunkOrigins=true nonSpiralGate=unchanged");
    }

    private static void requireCollision(Fixture fixture, BlockPos owner, Box query, VoxelShape direct) {
        require(overlap(direct, query), "Spiral engine fixture does not intersect the approved outline");
        List<BlockPos> owners = owners(fixture, query);
        require(owners.equals(List.of(owner)), "Engine missed/duplicated spiral owner " + owner + " for " + query + ": " + owners);
        int returned = 0;
        for (VoxelShape shape : fixture.view.getBlockCollisions(null, query)) {
            require(!VoxelShapes.matchesAnywhere(shape, direct, BooleanBiFunction.NOT_SAME), "Engine changed the spiral collision voxels");
            returned++;
        }
        require(returned == 1, "World collision path did not return the spiral exactly once");
        if (boundaryAxes(owner, query) == 2) {
            diagonal++;
            if (owner.equals(BlockPos.ORIGIN) && diagonalQuery == null) { diagonalQuery = query; diagonalShape = direct; }
        }
        samples++;
    }

    private static void diagonalWallDiscovery() {
        var wall = new DiagonalWallBlock(AbstractBlock.Settings.copy(Blocks.COBBLESTONE_WALL));
        var straight = wall.getDefaultState().with(Properties.UP, false)
                .with(Properties.NORTH_WALL_SHAPE, WallShape.LOW);
        var flat = new Fixture(Map.of(BlockPos.ORIGIN, straight));
        Vec3d from = new Vec3d(-.2, .5, .25), to = new Vec3d(1.2, .5, .25);
        require(straight.getCullingShape(flat.view, BlockPos.ORIGIN).raycast(from, to, BlockPos.ORIGIN) != null
                        && straight.getOutlineShape(flat.view, BlockPos.ORIGIN).raycast(from, to, BlockPos.ORIGIN) == null,
                "Opening the handrail changed its pre-existing culling geometry");
        var states = new HashMap<BlockPos, BlockState>();
        var wallState = wall.getDefaultState();
        // The lower landing uses a full support. The three higher sections follow actual northbound stairs.
        for (int i = 0; i < 4; i++) {
            BlockPos pos = BlockPos.ORIGIN.north(i).up(i);
            var support = i == 0 ? Blocks.STONE.getDefaultState() : Blocks.STONE_STAIRS.getDefaultState()
                    .with(Properties.HORIZONTAL_FACING, Direction.NORTH);
            states.put(pos.down(), support);
            states.put(pos, wallState);
        }
        var fixture = new Fixture(states);
        boolean steepOverhang = false;
        for (int i = 0; i < 4; i++) {
            BlockPos pos = BlockPos.ORIGIN.north(i).up(i);
            for (Box box : wallState.getCollisionShape(fixture.view, pos).getBoundingBoxes()) {
                double y = outerPoint(box.minY, box.maxY);
                if (!Double.isFinite(y)) continue;
                double z = outerPoint(box.minZ, box.maxZ);
                if (!Double.isFinite(z)) z = (box.minZ + box.maxZ) * .5;
                Box query = around(pos, (box.minX + box.maxX) * .5, y, z);
                require(owners(fixture, query).contains(pos), "Missing the rail at the edge of a Georgian stair flight");
                steepOverhang = true;
            }
        }
        require(steepOverhang, "Missing Georgian stair-flight vertical overhang");

        // The swept steep rails now stop exactly on their mitre plane. The high
        // shallow landing still has a real two-axis projection beneath the deck.
        var shallow = new HashMap<BlockPos, BlockState>();
        for (int i = 0; i < 4; i++) {
            BlockPos pos = BlockPos.ORIGIN.north(i).up((i + 1) / 2);
            shallow.put(pos, wallState);
            shallow.put(pos.down(), (i % 2 == 0 ? Blocks.SMOOTH_STONE : Blocks.SMOOTH_STONE_SLAB).getDefaultState());
        }
        BlockPos head = BlockPos.ORIGIN.north(3).up(2);
        shallow.put(head.north(), wallState);
        shallow.put(head.north().down(), Blocks.SMOOTH_STONE.getDefaultState());
        var landing = new Fixture(shallow);
        Box projection = around(head, .5, -3 / 16D, -4 / 16D);
        require(boundaryAxes(head, projection) == 2 && owners(landing, projection).contains(head),
                "Missing two-axis Georgian landing collision below the next cell");
    }

    private static double outerPoint(double low, double high) {
        if (low < 0) return (low + Math.min(high, 0)) * .5;
        if (high > 1) return (Math.max(low, 1) + high) * .5;
        return Double.NaN;
    }

    private static void remotePicks(StairsSpiralLargeBlock block) {
        var marker = new MarkerEntity(EntityType.MARKER, null);
        BlockPos owner = new BlockPos(-16, 2, 16);
        for (Direction facing : Direction.Type.HORIZONTAL) {
            int turn = (facing.getHorizontal() + 3) & 3;
            BlockState capped = block.getDefaultState().with(StairsSpiralLargeBlock.PART, StairsSpiralLargeBlock.Part.B)
                    .with(StairsSpiralLargeBlock.FACING, facing).with(StairsSpiralLargeBlock.CAP, true);
            // The north template's rectangular off-step fills (-0.5,-0.5) from y=12.01 to
            // y=15.99 px. The thin, approved walking plate deliberately starts at 15.5 px.
            Vec3d ridge = turnFromNorth(turn, -.5, 0, -.5).add(Vec3d.of(owner));
            Vec3d start = ridge.add(0, .50, 0), end = ridge.add(0, 1.5, 0);
            Fixture single = new Fixture(Map.of(owner, capped));
            var pick = single.view.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, marker));
            require(pick.getType() == HitResult.Type.BLOCK && pick.getBlockPos().equals(owner)
                    && Math.abs(pick.getPos().y - owner.getY() - 12.01 / 16) < 1e-5, "Could not select rendered landing underside " + facing);
            var movement = single.view.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, marker));
            require(movement.getBlockPos().equals(owner) && Math.abs(movement.getPos().y - owner.getY() - .96875) < 1e-5,
                    "A collider ray hit the selection surface instead of the walking plate");
            Fixture uncapped = new Fixture(Map.of(owner, capped.with(StairsSpiralLargeBlock.CAP, false)));
            var gap = uncapped.view.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, marker));
            require(gap.getType() == HitResult.Type.MISS, "Uncapped pivot filled landing aperture");
            BlockPos covering = BlockPos.ofFloored(ridge).up();
            Fixture shielded = new Fixture(Map.of(owner, capped, covering, Blocks.STONE.getDefaultState()));
            var shield = shielded.view.raycast(new RaycastContext(ridge.add(0, 3, 0), start, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, marker));
            require(shield.getBlockPos().equals(covering), "Spiral target pierced solid intervening block");
            BlockPos water = BlockPos.ofFloored(start);
            Fixture flooded = new Fixture(Map.of(owner, capped, water, Blocks.WATER.getDefaultState()));
            var waterHit = flooded.view.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.SOURCE_ONLY, marker));
            require(waterHit.getBlockPos().equals(water), "Remote stair hid a nearer water source in the same cell");
            var throughWater = flooded.view.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, marker));
            require(throughWater.getBlockPos().equals(owner), "Ignoring fluids lost the remote stair");
        }
    }

    private static Vec3d turnFromNorth(int turns, double x, double y, double z) {
        for (int i = 0; i < turns; i++) {
            double next = 1 - z;
            z = x;
            x = next;
        }
        return new Vec3d(x, y, z);
    }


    private static void strictNonSpiralControl() {
        require(diagonalQuery != null, "Missing actual two-boundary spiral regression query");
        Block ordinary = new Block(AbstractBlock.Settings.copy(Blocks.STONE)) {
            @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) { return diagonalShape; }
        };
        ordinary.getDefaultState().initShapeCache();
        require(ordinary.getDefaultState().exceedsCube() && overlap(diagonalShape, diagonalQuery), "Nonspiral negative control is ineffective");
        require(owners(new Fixture(Map.of(BlockPos.ORIGIN, ordinary.getDefaultState())), diagonalQuery).isEmpty(),
                "Spiral gate incorrectly admitted an unrelated block with the same wide voxels");
    }

    private static void ordinaryReadBudget() {
        Box query = new Box(.2, .2, .2, .3, .3, .3);
        for (Map<BlockPos, BlockState> map : List.of(Map.<BlockPos, BlockState>of(), Map.of(BlockPos.ORIGIN, Blocks.STONE.getDefaultState()))) {
            Fixture fixture = new Fixture(map);
            owners(fixture, query);
            require(fixture.reads == 19, "Spiral fix expanded ordinary collision queries: " + fixture.reads);
        }
    }

    private static List<BlockPos> owners(Fixture fixture, Box query) {
        List<BlockPos> result = new ArrayList<>();
        var iterator = new BlockCollisionSpliterator<>(fixture.view, null, query, false, (pos, shape) -> pos.toImmutable());
        iterator.forEachRemaining(result::add);
        return result;
    }

    private static boolean overlap(VoxelShape shape, Box query) { return VoxelShapes.matchesAnywhere(shape, VoxelShapes.cuboid(query), BooleanBiFunction.AND); }
    private static Box around(BlockPos owner, double x, double y, double z) {
        return new Box(owner.getX() + x - .002, owner.getY() + y - .002, owner.getZ() + z - .002,
                owner.getX() + x + .002, owner.getY() + y + .002, owner.getZ() + z + .002);
    }
    private static int boundaryAxes(BlockPos owner, Box box) {
        double[] low = {box.minX, box.minY, box.minZ}, high = {box.maxX, box.maxY, box.maxZ};
        int[] position = {owner.getX(), owner.getY(), owner.getZ()};
        int count = 0;
        for (int axis = 0; axis < 3; axis++) {
            int first = MathHelper.floor(low[axis] - 1e-7) - 1, last = MathHelper.floor(high[axis] + 1e-7) + 1;
            if (position[axis] < first || position[axis] > last) return -1;
            if (position[axis] == first || position[axis] == last) count++;
        }
        return count;
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }

    private static final class Fixture {
        final CollisionView view;
        int reads;
        Fixture(Map<BlockPos, BlockState> states) {
            view = (CollisionView) Proxy.newProxyInstance(CollisionView.class.getClassLoader(), new Class<?>[]{CollisionView.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getBlockState" -> { reads++; yield states.getOrDefault(args[0], Blocks.AIR.getDefaultState()); }
                        case "getChunkAsView" -> proxy;
                        case "getFluidState" -> states.getOrDefault(args[0], Blocks.AIR.getDefaultState()).getFluidState();
                        case "getEntityCollisions" -> List.of();
                        case "getWorldBorder" -> new WorldBorder();
                        case "getBlockEntity" -> null;
                        case "getHeight" -> 384;
                        case "getBottomY" -> -64;
                        default -> {
                            if (method.isDefault()) yield InvocationHandler.invokeDefault(proxy, method, args);
                            throw new UnsupportedOperationException(method.toString());
                        }
                    });
        }
    }
}
