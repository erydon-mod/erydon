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
    private static final String SOLID_LIGHT = "if(voxel==1u){light=vec4(0.0);}";
    // r5.11 dev1 packs two stamped voxels per texel. Match the small preprocessed
    // helper sections, independent of the pack name, dimension and lighting radius.
    private static final String PACKED_WRITE_SHA = "8ea562172bd08f355e2d27c5045e744794b761aaddff2957424eae1e95887f14";
    private static final String PACKED_READ_SHA = "37a6a73521f4ad14f0426b7a1318cb4a97c325379870075b6022c725dac7ca86";
    private static final String PACKED_UPDATE_SHA = "bc53e907b20a34df6d6ee310c7f80da4de9369d107c99b773589a846aaec095d";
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
                && !roots.isEmpty() && roots.stream().allMatch(root -> {
                    String cutout = sources.apply(root + "/gbuffers_terrain_cutout.vsh");
                    return (cutout == null || supportsMaterialRead(cutout))
                            && supportsSources(sources.apply(root + "/gbuffers_terrain.vsh"),
                            sources.apply(root + "/shadow.vsh"), sources.apply(root + "/shadowcomp.csh"),
                            sources.apply(root + "/shadowcomp_a.csh"));
                });
    }

    public static boolean ready() { return active; }

    private static boolean supportsMaterialRead(String vertex) {
        String code = COMMENTS.matcher(vertex).replaceAll("");
        return !ID.matcher(code).find() && unique(MATERIAL_READ, vertex, code);
    }

    static boolean supportsSources(String terrain, String shadow, String compute) {
        return supportsSources(terrain, shadow, compute, null);
    }

    static boolean supportsSources(String terrain, String shadow, String compute, String propagation) {
        if (terrain == null || shadow == null || compute == null || !supportsMaterialRead(terrain)) return false;
        String shadowCode = COMMENTS.matcher(shadow).replaceAll("");
        if (ID.matcher(shadowCode).find() || !unique(MATERIAL_READ, shadow, shadowCode)
                || !unique(VOXEL_FUNCTION, shadow, shadowCode) || !unique(VOXEL_VALUE, shadow, shadowCode)) return false;
        long calls = VOXEL_CALL.matcher(shadowCode).results().count();
        if (calls == 0 || calls != VOXEL_CALL.matcher(shadow).results().count()) return false;
        String compact = shadowCode.replaceAll("\\s+", "");
        if (!compact.contains("voidUpdateVoxelMap(intmat){if(mat==32000||mat<30000&&mat%2==1||mat<10000)return;")) {
            return false;
        }
        String firstPass = COMMENTS.matcher(compute).replaceAll("").replaceAll("\\s+", "");
        if (!compact.contains("VoxelMapAtomicExchange(")) {
            return compact.contains("imageStore(voxel_img,ivec3(voxelPos),uvec4(voxelData,0u,0u,0u));")
                    && firstPass.contains(SOLID_LIGHT);
        }
        // The first compute pass queues bricks. The second reads the packed ID.
        // Only substitute the input to CU's original exchange, hash and conflict tracking.
        if (propagation == null || !firstPass.contains("if(compute)actState[actBrickListStart+groupBrickBase+listSlot]=listEntry;")) {
            return false;
        }
        String secondPass = COMMENTS.matcher(propagation).replaceAll("").replaceAll("\\s+", "");
        return matchesSection(compact, "constuintvoxelMapLaneMask=", "returnVoxelMapAtomicUpdate(pos,value,false);}", PACKED_WRITE_SHA)
                && matchesSection(compact, "voidUpdateVoxelMap(intmat){", "}}", PACKED_UPDATE_SHA)
                && matchesSection(secondPass, "constuintvoxelMapLaneMask=", "returnGetVoxelVolumeRaw(pos)&32767u;}", PACKED_READ_SHA)
                && secondPass.contains("uintlistEntry=actState[actBrickListStart+brickIndex];")
                && secondPass.contains("uintrawData=copyBrick?0u:GetVoxelVolumeRaw(pos);")
                && secondPass.contains("uintvoxel=rawData&32767u;")
                && secondPass.contains(SOLID_LIGHT)
                && secondPass.contains("boolsolid=(rawData&32767u)==1u;");
    }

    private static boolean matchesSection(String code, String start, String end, String hash) {
        int from = code.indexOf(start);
        if (from < 0 || code.lastIndexOf(start) != from) return false;
        int to = code.indexOf(end, from + start.length());
        return to >= 0 && hash.equals(ComplementaryUnboundDev5SourceTransformer.sha256(code.substring(from, to + end.length())));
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
