package com.oliver.erydon.block;

import net.minecraft.block.Blocks;
import net.minecraft.block.enums.WallShape;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import static com.oliver.erydon.block.GeorgianWallGallery.place;
import static com.oliver.erydon.block.GeorgianWallOblique.mask;

/** Real item placement and world interaction across the two empty cells of a level 2:1 span. */
final class GeorgianWallObliqueChecks {
    private GeorgianWallObliqueChecks() {}

    static int verify(ServerWorld world, DiagonalWallBlock wall, DiagonalWallBlock ashlar,
                      BiConsumer<Boolean, String> check) {
        int count = 0;
        for (Direction major : Direction.Type.HORIZONTAL) {
            for (Direction minor : List.of(major.rotateYClockwise(), major.rotateYCounterclockwise())) {
                // The first half projects into the next chunk, even for the negative facings.
                BlockPos edge = new BlockPos(16 * ++count, 10, 1440);
                BlockPos a = major.getDirection() == Direction.AxisDirection.POSITIVE ? edge.offset(major, -1) : edge;
                BlockPos near = a.offset(major), far = near.offset(minor);
                BlockPos b = far.offset(major), c = b.offset(major, 2).offset(minor);
                BlockPos left = a.offset(minor), right = b.offset(minor, -1);
                var run = Set.of(a, b, c);
                GeorgianWallObstructionChecks.loadNeighbours(world, run);
                for (BlockPos pos : BlockPos.iterate(a, c)) {
                    world.removeBlock(pos, false);
                    world.setBlockState(pos.down(), Blocks.SMOOTH_STONE.getDefaultState());
                }
                place(world, wall, a);
                place(world, ashlar, b);
                int forward = mask(world, a), reverse = mask(world, b);
                check.accept(Integer.bitCount(forward) == 1 && Integer.bitCount(reverse) == 1 && forward != reverse,
                        "missing reciprocal 2:1 arms at " + a);
                verifyVisible(world, a, check);
                verifyVisible(world, b, check);
                interaction(world, a, b, check);
                interaction(world, b, a, check);

                for (BlockPos obstacle : List.of(near, far)) {
                    world.setBlockState(obstacle, Blocks.STONE_BRICKS.getDefaultState());
                    check.accept(mask(world, a) == 0 && mask(world, b) == 0, "2:1 crossed masonry at " + obstacle);
                    world.removeBlock(obstacle, false);
                    check.accept(mask(world, a) == forward && mask(world, b) == reverse,
                            "2:1 failed to reconnect after clearing " + obstacle);
                }
                place(world, wall, far);
                Direction diagonal = major.rotateYClockwise() == minor ? major : minor;
                check.accept(mask(world, a) == 0 && mask(world, b) == 0
                                && world.getBlockState(a).get(GeorgianWallGallery.diagonal(diagonal))
                                && world.getBlockState(b).get(GeorgianWallGallery.cardinal(major.getOpposite())) != WallShape.NONE,
                        "2:1 bypassed a connected 45-degree and straight run at " + a);
                world.removeBlock(far, false);

                // Two ordinary parallel walls one cell apart must not grow an X across the passage.
                place(world, wall, left);
                place(world, wall, right);
                for (BlockPos corner : List.of(a, left, b, right)) {
                    check.accept(mask(world, corner) == 0, "2:1 crossed parallel walls at " + corner);
                }
                world.removeBlock(left, false);
                world.removeBlock(right, false);
                place(world, wall, c);
                GeorgianWallObstructionChecks.recalc(world, wall, c, run, check);
                check.accept(mask(world, a) == forward && mask(world, b) == (forward | reverse) && mask(world, c) == reverse,
                        "three-wall 2:1 run broke after recalc at " + b);
                verifyVisible(world, b, check);
                check.accept(!DiagonalWallBlock.isPierSection(world.getBlockState(b)),
                        "straight 2:1 run acquired an isolated pier at " + b);
                world.removeBlock(b, false);
                check.accept(mask(world, a) == 0 && mask(world, c) == 0
                                && !collides(world, Vec3d.ofCenter(a).lerp(Vec3d.ofCenter(b), .375).add(0, .4, 0)),
                        "2:1 retained an arm after removing the centre wall at " + b);
                place(world, ashlar, b);
                check.accept(mask(world, b) == (forward | reverse), "2:1 replacement lost a neighbour at " + b);
            }
        }
        return count;
    }

    private static void verifyVisible(ServerWorld world, BlockPos pos, BiConsumer<Boolean, String> check) {
        var state = world.getBlockState(pos);
        check.accept(GeorgianWallOblique.visibleMask(world, pos, state) == mask(world, pos),
                "visible 2:1 arms differ from the clear routes at " + pos);
        var shape = state.getCollisionShape(world, pos);
        check.accept(shape == state.getCollisionShape(world, pos)
                        && shape.getBoundingBoxes().size() <= CollisionShapeBudget.MAX_BOXES,
                "2:1 collision missed the cache or exceeded the box budget at " + pos);
    }

    private static void interaction(ServerWorld world, BlockPos owner, BlockPos other, BiConsumer<Boolean, String> check) {
        var marker = new MarkerEntity(EntityType.MARKER, world);
        Vec3d delta = Vec3d.of(other.subtract(owner));
        Vec3d across = new Vec3d(-delta.z, 0, delta.x).normalize().multiply(.4);
        // Halfway between the quarter and midpoint balusters, outside either owning block.
        Vec3d gap = Vec3d.ofCenter(owner).add(delta.multiply(.375));
        var top = world.raycast(new RaycastContext(gap.add(0, .65, 0), gap,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        check.accept(top.getType() == HitResult.Type.BLOCK && top.getBlockPos().equals(owner) && top.getSide() == Direction.UP,
                "2:1 handrail pick missed its owner at " + owner);
        Vec3d post = Vec3d.ofCenter(owner).add(delta.multiply(.25));
        var baluster = world.raycast(new RaycastContext(post.add(across), post.subtract(across),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        check.accept(baluster.getType() == HitResult.Type.BLOCK && baluster.getBlockPos().equals(owner),
                "2:1 baluster pick missed its owner at " + owner);
        var through = world.raycast(new RaycastContext(gap.add(across), gap.subtract(across),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, marker));
        check.accept(through.getType() == HitResult.Type.MISS, "2:1 closed the baluster gap at " + owner);
        check.accept(collides(world, gap.add(0, -.45, 0)) && collides(world, gap.add(0, .4, 0)),
                "2:1 movement missed the base or handrail at " + owner);
    }

    private static boolean collides(ServerWorld world, Vec3d point) {
        return world.getBlockCollisions(null, Box.of(point, .02, .02, .02)).iterator().hasNext();
    }
}
