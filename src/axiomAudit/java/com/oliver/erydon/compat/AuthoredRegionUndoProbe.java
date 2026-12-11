package com.oliver.erydon.compat;

import com.moulberry.axiom.collections.PositionSet;
import com.moulberry.axiom.restrictions.AxiomPermission;
import com.moulberry.axiom.restrictions.AxiomPermissionSet;
import com.moulberry.axiom.restrictions.ClientRestrictions;
import com.moulberry.axiom.utils.RegionHelper;
import com.moulberry.axiom.world_modification.Dispatcher;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Native Axiom fill and undo, including the controls of cells replaced by ordinary stone. */
public final class AuthoredRegionUndoProbe {
    private AuthoredRegionUndoProbe() {}

    public static CompletableFuture<Void> start(MinecraftClient client, BlockPos origin) {
        var permissions = ClientRestrictions.permissions;
        var read = AxiomPermission.CHUNK_REQUESTBLOCKENTITY;
        if (!permissions.contains(read)) {
            return CompletableFuture.failedFuture(new AssertionError("Audit client must start with block data read permission"));
        }
        var allowed = EnumSet.allOf(AxiomPermission.class);
        allowed.removeIf(permission -> permission == AxiomPermission.ALL || permission == read || !permissions.contains(permission));
        var restricted = new AxiomPermissionSet(allowed, EnumSet.complementOf(allowed));
        return CompletableFuture.runAsync(() -> ClientRestrictions.permissions = restricted, client)
                .thenComposeAsync(ignored -> fillAndUndo(client, origin, false), client)
                .whenCompleteAsync((ignored, error) -> ClientRestrictions.permissions = permissions, client)
                .thenComposeAsync(ignored -> fillAndUndo(client, origin, true), client);
    }

    private static CompletableFuture<Void> fillAndUndo(MinecraftClient client, BlockPos origin, boolean restoreControls) {
        var server = client.getServer();
        var world = server.getWorld(client.world.getRegistryKey());
        var cells = AuthoredSettingsFixture.fixture();
        var selection = new PositionSet();
        for (BlockPos offset : cells.keySet()) {
            BlockPos pos = origin.add(offset);
            selection.add(pos.getX(), pos.getY(), pos.getZ());
        }
        BooleanSupplier restored = () -> cells.entrySet().stream().allMatch(entry ->
                client.world.getBlockState(origin.add(entry.getKey())).isOf(entry.getValue().getBlock()));
        var deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        return server.submit(() -> AuthoredSettingsFixture.seed(world, origin))
                .thenComposeAsync(ignored -> await(client, restored, deadline), client)
                .thenComposeAsync(ignored -> {
                    int before = Dispatcher.getHistoryPosition(false);
                    RegionHelper.pushPositionSetRegionChange(selection, Blocks.STONE.getDefaultState(), origin,
                            "Authored settings fill", 0);
                    return await(client, () -> Dispatcher.getHistoryPosition(false) > before && cells.keySet().stream()
                                    .allMatch(offset -> client.world.getBlockState(origin.add(offset)).isOf(Blocks.STONE)), deadline)
                            .thenCompose(done -> server.submit(() -> AuthoredSettingsFixture.verifyCleared(world, origin)))
                            .thenComposeAsync(done -> {
                                Dispatcher.setHistoryPosition(before);
                                return await(client, () -> Dispatcher.getHistoryPosition(false) == before && restored.getAsBoolean(), deadline);
                            }, client);
                }, client).thenCompose(ignored -> server.submit(() -> {
                    if (restoreControls) AuthoredSettingsFixture.verify(world, origin, BlockRotation.NONE);
                    else AuthoredSettingsFixture.verifyRestoredWithoutControls(world, origin);
                    System.out.println("ERYDON_AXIOM_FILL_UNDO_OK readPermission=" + restoreControls + " cells=" + cells.size());
                }));
    }

    private static CompletableFuture<Void> await(MinecraftClient client, BooleanSupplier ready, long deadline) {
        if (ready.getAsBoolean()) return CompletableFuture.completedFuture(null);
        if (System.nanoTime() > deadline) return CompletableFuture.failedFuture(new AssertionError("Axiom fill/undo timed out"));
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS, client))
                .thenCompose(ignored -> await(client, ready, deadline));
    }
}
