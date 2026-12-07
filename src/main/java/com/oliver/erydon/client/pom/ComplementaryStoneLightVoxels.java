package com.oliver.erydon.client.pom;

import com.oliver.erydon.HighPolishSettings;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.LayerBlock;
import com.oliver.erydon.block.LayerMultifaceBlock;
import com.oliver.erydon.block.SlopeVerticalLayerBlock;
import com.oliver.erydon.block.StoneLightOcclusion;
import com.oliver.erydon.util.ErydonLightUpdateQueue;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.SlabBlock;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EmptyBlockView;

import java.util.Set;
import java.util.function.Function;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Supplies Complementary's whole-cell coloured-light barrier for fully closed stone. */
public final class ComplementaryStoneLightVoxels {
    static final int SOLID_VOXEL_ID = 12066;
    private static final int SOLID_MIRROR_SHAPE = 12068;
    private static final int SOLID_HONED_SHAPE = 12070;
    private static final int SOLID_POLISHED_SHAPE = 12072;
    private static final int ALL_FACES = 63;
    private static final Set<String> MATERIALS = Set.copyOf(HighPolishSettings.MATERIALS);
    private static final Pattern MATERIAL_READ = Pattern.compile(
            "(?m)^[ \\t]*mat\\s*=\\s*int\\(\\s*mc_Entity\\.x\\s*\\+\\s*0\\.5\\s*\\)\\s*;");
    private static final Pattern VOXEL_FUNCTION = Pattern.compile(
            "\\bvoid\\s+UpdateVoxelMap\\(\\s*int\\s+mat\\s*\\)");
    private static final Pattern VOXEL_CALL = Pattern.compile("\\bUpdateVoxelMap\\(\\s*mat\\s*\\)\\s*;");
    private static final Pattern VOXEL_VALUE =
            Pattern.compile("\\bint\\s+voxelData\\s*=\\s*GetVoxelIDs\\(\\s*mat\\s*\\)\\s*;");
    private static final Pattern COMMENTS = Pattern.compile("/\\*.*?\\*/|//[^\\r\\n]*", Pattern.DOTALL);
    private static final Pattern ID = Pattern.compile("\\b(?:12066|12068|12070|12072)\\b");
    private static final String READ_AND_DECODE =
            "\n    int erydonVoxelMaterial = mat;\n"
                    + "    if (" + voxelId("mat") + ") {\n"
                    // Iris sends -1 for an unmapped ID. CU converts -1 + 0.5 to int 0.
                    + "        const int erydonSurfaceIds[4] = int[4](0, " + HighPolishShaderAdapter.SHAPE_ID + ", "
                    + HighPolishShaderAdapter.HONED_SHAPE_ID + ", " + HighPolishShaderAdapter.POLISHED_SHAPE_ID + ");\n"
                    + "        mat = erydonSurfaceIds[(mat - " + SOLID_VOXEL_ID + ") / 2];\n"
                    + "    }";
    private static volatile boolean active;

    private ComplementaryStoneLightVoxels() { }

    public static void reset() { active = false; }

    public static void preflight(boolean complementaryProfile, IntPredicate assignedId,
                                 Set<String> roots, Function<String, String> sources) {
        // Iris reuses one block-ID table while changing dimension-specific pipelines.
        // Only assign aliases if every possible ProgramSet can consume them.
        active = complementaryProfile && !assignedId.test(SOLID_VOXEL_ID) && !assignedId.test(SOLID_MIRROR_SHAPE)
                && !assignedId.test(SOLID_HONED_SHAPE) && !assignedId.test(SOLID_POLISHED_SHAPE)
                && !roots.isEmpty() && roots.stream().allMatch(root ->
                supportsSources(sources.apply(root + "/gbuffers_terrain.vsh"), sources.apply(root + "/shadow.vsh"),
                        sources.apply(root + "/shadowcomp.csh")));
    }

    public static boolean ready() { return active; }

    static boolean supportsSources(String terrain, String shadow, String lightPropagation) {
        if (terrain == null || shadow == null || lightPropagation == null) return false;
        String terrainCode = COMMENTS.matcher(terrain).replaceAll("");
        String shadowCode = COMMENTS.matcher(shadow).replaceAll("");
        if (ID.matcher(terrainCode).find() || ID.matcher(shadowCode).find()) return false;
        if (!unique(MATERIAL_READ, terrain, terrainCode) || !unique(MATERIAL_READ, shadow, shadowCode)
                || !unique(VOXEL_FUNCTION, shadow, shadowCode) || !unique(VOXEL_VALUE, shadow, shadowCode)) return false;
        long calls = VOXEL_CALL.matcher(shadowCode).results().count();
        if (calls == 0 || calls != VOXEL_CALL.matcher(shadow).results().count()) return false;
        String compact = shadowCode.replaceAll("\\s+", "");
        return compact.contains("voidUpdateVoxelMap(intmat){if(mat==32000||mat<30000&&mat%2==1||mat<10000)return;")
                && compact.contains("imageStore(voxel_img,ivec3(voxelPos),uvec4(voxelData,0u,0u,0u));")
                && COMMENTS.matcher(lightPropagation).replaceAll("").replaceAll("\\s+", "")
                        .contains("if(voxel==1u){light=vec4(0.0);}");
    }

    private static boolean unique(Pattern pattern, String raw, String code) {
        return pattern.matcher(raw).results().count() == 1 && pattern.matcher(code).results().count() == 1;
    }

    private static String voxelId(String variable) {
        return variable + " >= " + SOLID_VOXEL_ID + " && " + variable + " <= " + SOLID_POLISHED_SHAPE
                + " && " + variable + " % 2 == 0";
    }

    public static String adaptVertex(String program, String source) {
        boolean shadow = "shadow".equals(program);
        if (source == null || (!shadow && !"gbuffers_terrain".equals(program))) return source;
        String result = MATERIAL_READ.matcher(source)
                .replaceFirst(match -> Matcher.quoteReplacement(match.group() + READ_AND_DECODE));
        if (!shadow) return result;
        // The reserved ID reaches the light volume only. Shadow colour and the
        // separate reflection voxelizer still receive the original display ID.
        result = VOXEL_CALL.matcher(result).replaceAll("UpdateVoxelMap(erydonVoxelMaterial);");
        return VOXEL_VALUE.matcher(result).replaceFirst("int voxelData = " + voxelId("mat")
                + " ? 1 : GetVoxelIDs(mat);");
    }

    public static int classifyUnmappedStone(Object2IntMap<BlockState> ids) {
        if (!active) return 0;
        int classified = 0;
        for (var block : Registries.BLOCK) {
            var id = Registries.BLOCK.getId(block);
            if (!familyStone(id.getNamespace(), id.getPath())
                    || (!block.getDefaultState().isOpaque() && !canFillCell(block))) continue;
            for (BlockState state : block.getStateManager().getStates()) {
                if (ids.containsKey(state) || !isSolidState(state)) continue;
                ids.put(state, SOLID_VOXEL_ID);
                classified++;
            }
        }
        return classified;
    }

    public static boolean canFillCell(Block block) {
        return block instanceof SlabBlock || block instanceof LayerBlock || block instanceof EktabronBlock
                || block.getDefaultState().contains(Properties.LAYERS) || block instanceof LayerMultifaceBlock
                || block instanceof SlopeVerticalLayerBlock;
    }

    /** Retains the existing polish identity for stacked stone that closes all six light links. */
    public static int withFilledShapeBarrier(BlockState state, int material) {
        if (!active || StoneLightOcclusion.blockedFaces(state) != ALL_FACES || !canUseSolidPass(state)) {
            return material;
        }
        return switch (material) {
            case HighPolishShaderAdapter.SHAPE_ID -> SOLID_MIRROR_SHAPE;
            case HighPolishShaderAdapter.HONED_SHAPE_ID -> SOLID_HONED_SHAPE;
            case HighPolishShaderAdapter.POLISHED_SHAPE_ID -> SOLID_POLISHED_SHAPE;
            default -> material;
        };
    }

    private static boolean isSolidState(BlockState state) {
        return canUseSolidPass(state)
                && !ErydonLightUpdateQueue.isConfiguredLight(state)
                && (StoneLightOcclusion.blockedFaces(state) == ALL_FACES
                        || state.isOpaqueFullCube(EmptyBlockView.INSTANCE, BlockPos.ORIGIN));
    }

    private static boolean canUseSolidPass(BlockState state) {
        return state.getLuminance() == 0 && state.getFluidState().isEmpty()
                && RenderLayers.getBlockLayer(state) != RenderLayer.getTranslucent();
    }

    static boolean familyStone(String namespace, String path) {
        if (!"erydon".equals(namespace) && !"daedalon".equals(namespace)) return false;
        int firstSeparator = path.indexOf('_');
        return firstSeparator > 0 && MATERIALS.contains(path.substring(0, firstSeparator))
                && !path.contains("_diaphanes_");
    }
}
