package com.oliver.erydon.block;

import net.minecraft.server.network.ServerPlayerEntity;
import com.oliver.erydon.options.OptionPolicy;
import net.minecraft.world.World;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.Hand;
import net.minecraft.util.ActionResult;
import net.minecraft.entity.player.PlayerEntity;
import com.oliver.erydon.ErydonConfig;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import org.jetbrains.annotations.Nullable;

public final class OilBurnerBlock extends Block implements ConfigurableLuminance {

    public static final BooleanProperty OFFSET = BooleanProperty.of("offset");
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;

    private static final FireVesselShapes CENTERED = FireVesselShapes.load("oil_burner");
    private static final FireVesselShapes[] OFFSET_SHAPES = offsetShapes();

    private static FireVesselShapes[] offsetShapes() {
        FireVesselShapes[] shapes = new FireVesselShapes[4];
        shapes[0] = FireVesselShapes.load("oil_burner_offset");
        for (int i = 1; i < shapes.length; i++) shapes[i] = shapes[i - 1].rotateClockwise();
        return shapes;
    }

    public OilBurnerBlock(Settings settings) {
        super(settings);
        this.setDefaultState(this.getStateManager().getDefaultState()
                .with(OFFSET, false)
                .with(FACING, Direction.NORTH));
    }

    public static int luminance(BlockState state) {
        return ErydonConfig.oilBurnerLightLevel();
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos,
                              PlayerEntity player, Hand hand, BlockHitResult hit) {
        if (!OptionPolicy.primary(state, player, hand)) return ActionResult.PASS;
        if (world.isClient) return ActionResult.SUCCESS;
        return player instanceof ServerPlayerEntity server && OptionPolicy.apply(server, pos, state, state.cycle(OFFSET))
                ? ActionResult.CONSUME : ActionResult.FAIL;
    }

    @Override
    public int configuredLuminance(BlockState state) {
        return luminance(state);
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(OFFSET, FACING);
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext ctx) {
        return this.getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        return state.rotate(mirror.getRotation(state.get(FACING)));
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return outlineShapeFor(state.get(OFFSET), state.get(FACING));
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return collisionShapeFor(state.get(OFFSET), state.get(FACING));
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return VoxelShapes.empty();
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    static VoxelShape collisionShapeFor(boolean offset, Direction facing) {
        return shapes(offset, facing).body();
    }

    static VoxelShape outlineShapeFor(boolean offset, Direction facing) {
        return shapes(offset, facing).outline();
    }

    private static FireVesselShapes shapes(boolean offset, Direction facing) {
        return offset ? OFFSET_SHAPES[Math.floorMod(facing.getHorizontal() - Direction.NORTH.getHorizontal(), 4)]
                : CENTERED;
    }
}
