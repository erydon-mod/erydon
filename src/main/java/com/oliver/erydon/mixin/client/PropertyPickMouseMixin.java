package com.oliver.erydon.mixin.client;

import com.oliver.erydon.client.ErydonPropertyPickGesture;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
abstract class PropertyPickMouseMixin {
    @Inject(method = {"onMouseButton", "onMouseScroll"}, at = @At("HEAD"))
    private void erydon$cancelMouseChord(CallbackInfo ci) {
        ErydonPropertyPickGesture.cancel();
    }
}
