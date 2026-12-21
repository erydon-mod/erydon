package com.oliver.erydon.mixin;

import com.oliver.erydon.block.AlcoveBlock;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import com.oliver.erydon.block.CeilingBlock;
import com.oliver.erydon.block.ChimneyBlock;
import com.oliver.erydon.block.ColumnBlock;
import com.oliver.erydon.block.ColumnComponents;
import com.oliver.erydon.block.CoverBlock;
import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.block.CorniceAssemblyDebugControls;
import com.oliver.erydon.block.DoubleCircularColumnBlock;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronDebugControls;
import com.oliver.erydon.block.LightBlock;
import com.oliver.erydon.block.LightPendantBlock;
import com.oliver.erydon.block.StairsSpiralLargeBlock;
import com.oliver.erydon.block.SurroundBlock;
import com.oliver.erydon.block.WindowArchBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
import com.oliver.erydon.block.WindowGothicBlock;
import com.oliver.erydon.compat.daedalon.CapitalDebugControls;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.DebugStickItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

// The later-applied lower-priority HEAD injection runs before the older companion's handler.
@Mixin(value=DebugStickItem.class,priority=900)
public abstract class DebugStickItemMixin {
    @Inject(method="use",at=@At("HEAD"),cancellable=true)
    private void erydon$companionCapitalControls(PlayerEntity player,BlockState state,WorldAccess world,
            BlockPos pos,boolean update,ItemStack stack,CallbackInfoReturnable<Boolean> callback) {
        if (state.getBlock() instanceof EktabronBlock && world instanceof World mutableWorld) {
            callback.setReturnValue(EktabronDebugControls.use(player, state, mutableWorld, pos, update, stack));
        } else if (state.getBlock() instanceof CorniceAssemblyBlock && world instanceof World mutableWorld) {
            callback.setReturnValue(CorniceAssemblyDebugControls.use(player, mutableWorld, pos, update, stack));
        } else if(CapitalDebugControls.handles(state)) callback.setReturnValue(
                CapitalDebugControls.use(player,state,world,pos,update,stack));
        else if (update && state.getBlock() instanceof ColumnBlock column && ColumnComponents.turnsTogether(state)
                && player.isCreativeLevelTwoOp()) {
            var selected = stack.getSubNbt("DebugProperty");
            if (selected != null) {
                String name = selected.getString(Registries.BLOCK.getId(column).toString());
                if (name.equals(ColumnBlock.CAPITAL_ORIENTATION.getName()) || name.equals(ColumnBlock.BASE_ORIENTATION.getName())) {
                    column.turnColumn(state, world, pos, player);
                    callback.setReturnValue(true);
                }
            }
        } else if (update && player.isCreativeLevelTwoOp() && state.getBlock() instanceof ArchRomanesqueBlock arch
                && world instanceof World mutableWorld) {
            var selected = stack.getSubNbt("DebugProperty");
            String blockId = Registries.BLOCK.getId(arch).toString();
            if (selected != null && ArchRomanesqueBlock.WIDTH.getName().equals(selected.getString(blockId))) {
                int width = arch.cycleDebugWidth(mutableWorld, pos, player.shouldCancelInteraction());
                player.sendMessage(Text.translatable("item.minecraft.debug_stick.update", "width", Integer.toString(width)), true);
                callback.setReturnValue(true);
            }
        }
    }

    @Redirect(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/state/StateManager;getProperties()Ljava/util/Collection;"))
    private Collection<Property<?>> erydon$visibleProperties(StateManager<?, ?> manager,
            PlayerEntity player, BlockState state, WorldAccess world, BlockPos pos, boolean update, ItemStack stack) {
        Block block = state.getBlock();
        List<Property<?>> visible = manager.getProperties().stream()
                .filter(property -> !erydon$isHidden(block, property))
                .sorted(Comparator.comparingInt(property ->
                        (block instanceof WindowArchBlock || block instanceof WindowFrenchGeorgianBlock
                                || block instanceof WindowGothicBlock)
                                && property == WindowArchBlock.GLASS ? 0
                                : ((block instanceof WindowFrenchGeorgianBlock || block instanceof WindowGothicBlock)
                                && property == WindowFrenchGeorgianBlock.SILL_SIDE
                                || block instanceof WindowArchBlock && property == WindowArchBlock.SILL_ENABLED) ? 1 : 2))
                .toList();
        return visible;
    }

    @Redirect(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/state/StateManager;getProperty(Ljava/lang/String;)Lnet/minecraft/state/property/Property;"))
    private Property<?> erydon$visibleSelectedProperty(StateManager<?, ?> manager, String name,
            PlayerEntity player, BlockState state, WorldAccess world, BlockPos pos, boolean update, ItemStack stack) {
        Property<?> property = manager.getProperty(name);
        return property != null && erydon$isHidden(state.getBlock(), property) ? null : property;
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/WorldAccess;setBlockState(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;I)Z"), index = 2)
    private int erydon$pilasterUpdateFlags(BlockPos pos, BlockState edited, int flags) {
        return edited.getBlock() instanceof com.oliver.erydon.block.CircularPilasterBlock
                ? (flags & ~Block.FORCE_STATE) | Block.NOTIFY_ALL : flags;
    }

    private static boolean erydon$isHidden(Block block, Property<?> property) {
        if (block instanceof ColumnBlock && property == ColumnBlock.BASE_ORIENTATION
                && ColumnComponents.turnsTogether(block.getDefaultState())) return true;
        if (block instanceof EktabronBlock) return true;
        if (block instanceof CeilingBlock) return property == CeilingBlock.UNUSED;
        if (block instanceof ArchRomanesqueBlock) {
            return property == ArchRomanesqueBlock.ARRANGEMENT || property == ArchRomanesqueBlock.REFLECTED;
        }
        if (block instanceof AlcoveBlock) return property == AlcoveBlock.PART;
        if (block instanceof CoverBlock) return property == CoverBlock.EXT;
        if (block instanceof LightBlock) return property == LightBlock.PART;
        if (block instanceof LightPendantBlock) return property == LightPendantBlock.PART;
        if (block instanceof ChimneyBlock) return property == ChimneyBlock.PART;
        if (block instanceof StairsSpiralLargeBlock) return property == StairsSpiralLargeBlock.PART;
        if (block instanceof DoubleCircularColumnBlock) {
            return property == DoubleCircularColumnBlock.X || property == DoubleCircularColumnBlock.Z;
        }
        if (block instanceof SurroundBlock) return property == SurroundBlock.SECTION;
        if (block instanceof WindowArchBlock) {
            return property == WindowArchBlock.PIECE || property == WindowArchBlock.SILL;
        }
        if (block instanceof WindowGothicBlock) return property == WindowGothicBlock.JOIN;
        if (block instanceof WindowFrenchGeorgianBlock) {
            return property == WindowFrenchGeorgianBlock.HINGE
                    || property == WindowFrenchGeorgianBlock.CORNER;
        }
        return false;
    }
}
