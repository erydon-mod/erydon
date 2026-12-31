package com.oliver.erydon.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.oliver.erydon.client.model.MultipartLoadCache;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.json.MultipartModelComponent;
import net.minecraft.client.render.model.json.MultipartModelSelector;
import net.minecraft.state.StateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Predicate;

@Mixin(MultipartModelComponent.class)
public abstract class MultipartComponentPredicateMixin {
    @Shadow @Final private MultipartModelSelector selector;

    @WrapMethod(method = "getPredicate", require = 0)
    private Predicate<BlockState> erydon$predicate(StateManager<Block, BlockState> manager,
                                                   Operation<Predicate<BlockState>> original) {
        return MultipartLoadCache.predicate((MultipartModelComponent) (Object) this, selector, manager, original);
    }
}
