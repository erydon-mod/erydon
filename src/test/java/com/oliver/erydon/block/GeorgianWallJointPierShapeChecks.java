package com.oliver.erydon.block;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.block.enums.StairShape;

import java.util.List;
import java.util.function.BiConsumer;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.*;

/** Exercise the interaction geometry with the same loaded block classes as the server. */
final class GeorgianWallJointPierShapeChecks {
    private GeorgianWallJointPierShapeChecks() {}

    static void check(BiConsumer<Boolean, String> check) {
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (Mode mode : List.of(
                    new Mode(Part.LOWER, facing, Profile.STEEP_45, Variant.ONRAMP),
                    new Mode(Part.LOWER, facing, Profile.STEEP_45, Variant.OFFRAMP),
                    new Mode(Part.LOWER, facing, Profile.SHALLOW_27, Variant.ONRAMP),
                    new Mode(Part.UPPER, facing, Profile.SHALLOW_27, Variant.OFFRAMP),
                    new Mode(Part.LOWER, facing, Profile.STEEP_45, Variant.REGULAR),
                    new Mode(Part.LOWER, facing, Profile.SHALLOW_27, Variant.REGULAR),
                    new Mode(Part.UPPER, facing, Profile.SHALLOW_27, Variant.REGULAR))) {
                Direction side = switch (mode.variant()) {
                    case ONRAMP -> facing.getOpposite();
                    case OFFRAMP -> facing;
                    case REGULAR -> facing.rotateYClockwise();
                };
                int arms = GeorgianWallJunction.bit(side);
                int rise = GeorgianWallJunction.centreRise(mode);
                VoxelShape enabled = GeorgianWallInteractionShapes.shapeFor(mode, arms, true);
                VoxelShape disabled = GeorgianWallInteractionShapes.shapeFor(mode, arms, false);
                // Through the outer corner of the pier footing, clear of the baluster and rail.
                Vec3d start = new Vec3d(3 / 16D, (rise - 1) / 16D, 3 / 16D);
                Vec3d end = start.add(0, 2 / 16D, 0);
                var grade = new GeorgianWallPierFooting(mode.profile() == Profile.STEEP_45 ? 1 : .5F,
                        mode.part() == Part.UPPER ? -.5F : 0, facing, StairShape.STRAIGHT);
                var seated = GeorgianWallInteractionShapes.shapeFor(mode, arms, true, grade);
                double floor = grade.height(3 / 16F, 3 / 16F);
                Vec3d below = new Vec3d(start.x, floor - .15, start.z);
                Vec3d inside = new Vec3d(start.x, (floor + rise / 16D) * .5, start.z);
                check.accept(enabled.raycast(start, end, BlockPos.ORIGIN) != null
                                && disabled.raycast(start, end, BlockPos.ORIGIN) == null
                                && enabled == GeorgianWallInteractionShapes.shapeFor(mode, arms, true)
                                && disabled == GeorgianWallInteractionShapes.shapeFor(mode, arms, false)
                                && seated.raycast(below, inside, BlockPos.ORIGIN) != null
                                && seated.raycast(below, below.add(0, .025, 0), BlockPos.ORIGIN) == null,
                        "Georgian wall joint footing or cached shape at " + mode);
            }
        }
    }
}
