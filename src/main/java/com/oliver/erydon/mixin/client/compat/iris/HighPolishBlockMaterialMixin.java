package com.oliver.erydon.mixin.client.compat.iris;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.client.ErydonHighPolish;
import com.oliver.erydon.client.PolishedStoneMaterials;
import com.oliver.erydon.client.pom.ComplementaryStoneLightVoxels;
import com.oliver.erydon.client.pom.HighPolishShaderAdapter;
import com.oliver.erydon.util.ErydonLightUpdateQueue;
import com.oliver.erydon.block.CoverBlock;
import com.oliver.erydon.block.WindowArchBlock;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock;
import com.oliver.erydon.block.WindowGothicBlock;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Shader-load-only classification. Both model formats use this same state map. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.materialmap.BlockMaterialMapping", remap = false)
abstract class HighPolishBlockMaterialMixin {
    @Inject(method = "createBlockStateIdMap", at = @At("RETURN"), remap = false, require = 1)
    private static void erydon$assignOpaquePolish(CallbackInfoReturnable<Object2IntMap<BlockState>> cir) {
        Object2IntMap<BlockState> ids = cir.getReturnValue();
        erydon$assignPolish(ids);
        // Iris uses the owner's block-state ID for its animated block-entity draw.
        // Preserve explicit pack mappings. Never classify an unrelated entity by colour.
        if (HighPolishShaderAdapter.glauxIdFree() && HighPolishShaderAdapter.labPbrEnabled()) {
            var owl = Registries.BLOCK.getOrEmpty(new Identifier("daedalon", "glaux"));
            if (owl.isPresent() && !ids.containsValue(HighPolishShaderAdapter.GLAUX_ID)) {
                for (var state : owl.get().getStateManager().getStates()) {
                    ids.putIfAbsent(state, HighPolishShaderAdapter.GLAUX_ID);
                }
            }
        }
        int voxels = ComplementaryStoneLightVoxels.classifyUnmappedStone(ids);
        if (voxels > 0) Erydon.LOGGER.info("[erydon] Complementary coloured light now occludes {} unmapped stone states.", voxels);
    }

    @Unique
    private static void erydon$assignPolish(Object2IntMap<BlockState> ids) {
        if (!HighPolishShaderAdapter.ready()) {
            if (HighPolishShaderAdapter.requested()) {
                Erydon.LOGGER.warn("[erydon] High polish skipped because shader preparation is incomplete: {}",
                        HighPolishShaderAdapter.status());
            }
            return;
        }
        // Refuse a colliding shader mapping rather than changing another mod's material.
        var mappedIds = ids.values().iterator();
        while (mappedIds.hasNext()) {
            if (HighPolishShaderAdapter.isReservedMaterial(mappedIds.nextInt())) {
                Erydon.LOGGER.warn("[erydon] Opaque high polish skipped: reserved shader material ID collision.");
                return;
            }
        }
        int count = 0;
        for (var block : Registries.BLOCK) {
            var id = Registries.BLOCK.getId(block);
            boolean erydon = Erydon.MOD_ID.equals(id.getNamespace());
            // Cover material IDs preserve paper-thin geometry, including lit covers.
            // It must not inherit the player's stone, glazing or two-way options.
            if (erydon && block instanceof CoverBlock) {
                int coverMaterial = switch (id.getPath()) {
                    case "cover_bronze" -> HighPolishShaderAdapter.COVER_BRONZE_GLOSS_ID;
                    case "cover_silver" -> HighPolishShaderAdapter.COVER_SILVER_GLOSS_ID;
                    default -> HighPolishShaderAdapter.COVER_GLOSS_ID;
                };
                for (BlockState state : block.getStateManager().getStates()) {
                    ids.put(state, state.get(CoverBlock.FINISH) == CoverBlock.CoverFinish.GLOSS
                            ? coverMaterial : HighPolishShaderAdapter.COVER_MATTE_ID);
                    count++;
                }
                continue;
            }
            boolean stone = PolishedStoneMaterials.includes(id.getNamespace(), id.getPath());
            var level = stone ? PolishedStoneMaterials.level(ErydonHighPolish.activeSettings(), id.getPath()) : null;
            boolean window = erydon && (block instanceof WindowArchBlock || block instanceof WindowFrenchGeorgianBlock
                    || block instanceof WindowGothicBlock);
            boolean mirror = HighPolishShaderAdapter.profile() == HighPolishShaderAdapter.Profile.COMPLEMENTARY
                    && ErydonHighPolish.twoWayEnabled() && window;
            boolean glazing = ErydonHighPolish.activeSettings().glazingEnabled()
                    && erydon && (window || id.getPath().startsWith("glazing_"));
            boolean column = erydon && HighPolishShaderAdapter.columnsReady()
                    && PolishedStoneMaterials.isReflectionColumn(id.getPath());
            if (!stone && !mirror && !column && !glazing) continue;
            boolean spiral = erydon && id.getPath().endsWith("_stairs_spiral_large");
            boolean fillable = erydon && ComplementaryStoneLightVoxels.canFillCell(block);
            for (BlockState state : block.getStateManager().getStates()) {
                // Preserve specialised light-source shader classifications.
                // Preserve the saved light mode even when its configured maximum is currently zero.
                // Raising that maximum later must not require rebuilding Iris's material map.
                if (ErydonLightUpdateQueue.isConfiguredLight(state) || state.getLuminance() > 0) continue;
                if (column) {
                    ids.put(state, HighPolishShaderAdapter.columnMaterialId(level));
                    count++;
                    continue;
                }
                // Keep frames separate from inlay-bearing shapes even with glass polish off.
                if ((stone || glazing) && window
                        || mirror && state.get(WindowArchBlock.GLASS).isTwoWay()) {
                    ids.put(state, stone ? HighPolishShaderAdapter.mirrorFrameId(level)
                            : HighPolishShaderAdapter.MIRROR_NORMAL_FRAME_ID);
                    count++;
                    continue;
                }
                if (glazing) {
                    ids.put(state, HighPolishShaderAdapter.GLAZING_ID);
                    count++;
                    continue;
                }
                if (!stone) continue;
                int material = HighPolishShaderAdapter.materialId(level,
                        state.isOpaqueFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN), spiral);
                if (fillable && !ids.containsKey(state)) {
                    material = ComplementaryStoneLightVoxels.withFilledShapeBarrier(state, material);
                }
                ids.put(state, material);
                count++;
            }
        }
        Erydon.LOGGER.info("[erydon] Opaque high polish classified {} block states; no water-neighbour scans.", count);
    }
}
