package com.oliver.erydon.mixin.client;

import net.minecraft.resource.LifecycledResourceManager;
import net.minecraft.resource.ReloadableResourceManagerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ReloadableResourceManagerImpl.class)
public interface ActiveResourceManagerAccessor {
    @Accessor("activeManager")
    LifecycledResourceManager erydon$activeManager();
}
