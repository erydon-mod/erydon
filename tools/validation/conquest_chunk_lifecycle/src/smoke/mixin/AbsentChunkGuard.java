package smoke.mixin;

import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import smoke.ErydonConquestSmoke;

@Mixin(ServerChunkManager.class)
abstract class AbsentChunkGuard {
    @Inject(method = "getChunk(IILnet/minecraft/world/chunk/ChunkStatus;Z)Lnet/minecraft/world/chunk/Chunk;", at = @At("HEAD"))
    private void guardAbsentNeighbour(int x, int z, ChunkStatus status, boolean create, CallbackInfoReturnable<Chunk> callback) {
        ErydonConquestSmoke.observe((ServerChunkManager) (Object) this, x, z, status, create);
    }
}
