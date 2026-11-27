package com.oliver.erydon.mixin.client;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MinecraftClient.class)
public interface PropertyPickInvoker {
    @Invoker("doItemPick")
    void erydon$pickBlock();
}
