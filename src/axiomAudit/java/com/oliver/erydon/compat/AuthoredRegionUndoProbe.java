package com.oliver.erydon.compat;

import com.moulberry.axiom.collections.PositionSet;
import com.moulberry.axiom.restrictions.AxiomPermission;
import com.moulberry.axiom.restrictions.AxiomPermissionSet;
import com.moulberry.axiom.restrictions.ClientRestrictions;
import com.oliver.erydon.client.compat.axiom.AxiomRegionSettings;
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
        var server = client.getServer();
        var world = server.getWorld(client.world.getRegistryKey());
        var cells = AuthoredSettingsFixture.fixture();
        // Exercise the restricted-player branch on this disposable client before sending any edits.
        var permissions = ClientRestrictions.permissions;
        try {
            ClientRestrictions.permissions = new AxiomPermissionSet(EnumSet.noneOf(AxiomPermission.class),
                    EnumSet.of(AxiomPermission.CHUNK_REQUESTBLOCKENTITY));
            if (AxiomRegionSettings.captures(cells.get(BlockPos.ORIGIN).getBlock())) {
                return CompletableFuture.failedFuture(new AssertionError("Region fill requested restricted block data"));
            }
        } finally {
            ClientRestrictions.permissions = permissions;
        }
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
                }, client).thenCompose(ignored -> server.submit(
                        () -> AuthoredSettingsFixture.verify(world, origin, BlockRotation.NONE)));
    }

    private static CompletableFuture<Void> await(MinecraftClient client, BooleanSupplier ready, long deadline) {
        if (ready.getAsBoolean()) return CompletableFuture.completedFuture(null);
        if (System.nanoTime() > deadline) return CompletableFuture.failedFuture(new AssertionError("Axiom fill/undo timed out"));
        return CompletableFuture.runAsync(() -> {}, CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS, client))
                .thenCompose(ignored -> await(client, ready, deadline));
    }
}
