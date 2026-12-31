package com.oliver.erydon.client.model;

import com.oliver.erydon.block.AlcoveBlock.AlcovePart;
import com.oliver.erydon.block.AlcoveBlock.AlcoveSpan;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelResolver;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BasicBakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A transparent child wrapper must not hide the fitted Gothic crowns. */
final class GothicReliefLaunchChecks {
    private static final String ARCH = "glacium_arch_gothic";
    private static final String ALCOVE = "glacium_alcove_gothic";

    private GothicReliefLaunchChecks() { }

    static void run(ModelResolver baseline, ModelResolver shared, Sprite sprite, boolean continuity) throws Exception {
        // The caller's ContinuityFixture supplies the headless client needed by RenderUtil.
        var wrapper = continuity ? Class.forName("me.pepperbell.continuity.client.model.EmissiveBakedModel")
                .asSubclass(BakedModel.class).getConstructor(BakedModel.class) : null;
        for (var resolver : List.of(baseline, shared)) {
            checkArchFinishes(resolver, sprite);
            if (resolver == shared) checkCtmCache(resolver, sprite);
            Map<Identifier, BakedModel> children = new HashMap<>();
            for (String suffix : ArchRomanesqueBakedModel.modelSuffixes(ARCH)) {
                Identifier id = ArchRomanesqueBakedModel.modelId(ARCH, suffix);
                children.put(id, RawArchModelLoadingLaunchChecks.bake(resolver, id, sprite));
            }
            for (String suffix : AlcoveBakedModel.modelSuffixes(ALCOVE)) {
                Identifier id = AlcoveBakedModel.modelId(ALCOVE, suffix);
                children.put(id, RawArchModelLoadingLaunchChecks.bake(resolver, id, sprite));
            }
            var plain = checkSelection(children, resolver == shared, "plain");
            for (var entry : children.entrySet()) {
                BakedModel child = entry.getValue();
                entry.setValue(continuity ? wrapper.newInstance(child) : new Forward(child));
            }
            String label = continuity ? "EmissiveBakedModel" : "Fabric";
            compare(plain, checkSelection(children, resolver == shared, label), label);
            children.replaceAll((id, model) -> new Forward(model));
            compare(plain, checkSelection(children, resolver == shared, "nested"), "nested");
            checkStructuralOverride(children, sprite);
        }
        System.out.println("ERYDON_GOTHIC_RELIEF_OK wrapper=" + (continuity ? "EmissiveBakedModel" : "Fabric")
                + " baseline=true shared=true emittedFacesMatch=true structuralFallback=true");
    }

    /** Keep the state identical so only the selected crown can distinguish the cached geometry. */
    private static void checkCtmCache(ModelResolver resolver, Sprite sprite) throws Exception {
        Block block = Registries.BLOCK.get(new Identifier("erydon", "probe_arch_gothic"));
        var corner = block.getDefaultState().with(ArchRomanesqueBlock.WIDTH, 3)
                .with(ArchRomanesqueBlock.FACING, Direction.NORTH)
                .with(ArchRomanesqueBlock.ARRANGEMENT, ArchRomanesqueBlock.Arrangement.TRIPLE_TOP_L);
        var plain = ctmRenderer(block, "glacium_hewn_arch_gothic", resolver, sprite);
        var carved = ctmRenderer(block, ARCH, resolver, sprite);
        var field = ErydonCtmService.class.getDeclaredField("repeatSpritesBySet");
        field.setAccessible(true);
        @SuppressWarnings("unchecked") var cache = (Map<String, Sprite[]>) field.get(ErydonCtmService.get(null));
        Sprite[] bank = new Sprite[36];
        Arrays.fill(bank, sprite);
        Sprite[] old = cache.put("glacium", bank);
        try {
            for (var order : List.of(List.of(plain, carved), List.of(carved, plain))) {
                ArchRepeatCtmRenderer.clearGeometryCache();
                for (var renderer : order) {
                    var mesh = ArchBoundaryVisibilityLaunchChecks.emitMesh(renderer, corner,
                            Blocks.AIR.getDefaultState(), false, false);
                    int[] counts = new int[2];
                    mesh.forEach(quad -> {
                        counts[0]++;
                        for (int i = 0; i < 4; i++) {
                            if (quad.z(i) < -0.01F || quad.z(i) > 1.01F) {
                                counts[1]++;
                                break;
                            }
                        }
                    });
                    if (renderer == carved && com.oliver.erydon.client.pom.ErydonCuPomRuntimeState.activeState()
                            == com.oliver.erydon.client.pom.ErydonCuPomRuntimeState.State.NO_POM) {
                        require(counts[0] < 2000, "Unnecessary no-shader spandrel subdivision: " + counts[0]);
                        System.out.println("ERYDON_GOTHIC_NO_POM templates=" + counts[0]);
                    }
                    require(counts[0] > 0 && (renderer == carved ? counts[1] >= 300 : counts[1] == 0),
                            "Gothic CTM cache mixed finishes. Carved first=" + (order.get(0) == carved)
                                    + ", expected carving=" + (renderer == carved) + ", projecting faces=" + counts[1]);
                }
            }
            System.out.println("ERYDON_GOTHIC_CTM_CACHE_OK plainFirst=true carvedFirst=true");
        } finally {
            if (old == null) cache.remove("glacium"); else cache.put("glacium", old);
            ArchRepeatCtmRenderer.clearGeometryCache();
        }
    }

    private static ArchRepeatCtmRenderer ctmRenderer(Block block, String path, ModelResolver resolver,
                                                      Sprite sprite) throws Exception {
        var children = new ArchRomanesqueBakedModel.ChildModels(path,
                id -> RawArchModelLoadingLaunchChecks.bake(resolver, id, sprite));
        var model = new ArchRomanesqueBakedModel(children.get("corner_large_upper"));
        var field = ArchRomanesqueBakedModel.class.getDeclaredField("children");
        field.setAccessible(true);
        @SuppressWarnings("unchecked") var cache = (Map<Block, ArchRomanesqueBakedModel.ChildModels>) field.get(model);
        cache.put(block, children);
        return new ArchRepeatCtmRenderer(model, "glacium", ArchRepeatCtmRenderer.Family.GOTHIC);
    }

    private static void checkArchFinishes(ModelResolver resolver, Sprite sprite) {
        for (String finish : List.of("hewn", "rusticated", "ashlar", "rock")) {
            String path = "glacium_" + finish + "_arch_gothic";
            Map<Identifier, BakedModel> originals = new HashMap<>();
            var arch = new ArchRomanesqueBakedModel.ChildModels(path, id ->
                    originals.computeIfAbsent(id, key -> RawArchModelLoadingLaunchChecks.bake(resolver, key, sprite)));
            boolean carved = finish.equals("rock");
            require((arch.get("corner_short") != null) == carved, path + " chose the wrong crown");
            for (String suffix : ArchRomanesqueBakedModel.modelSuffixes(path)) {
                var original = originals.get(ArchRomanesqueBakedModel.modelId(path, suffix));
                require(original != null && (arch.get(suffix) != original) == carved,
                        path + " wrong relief selection for " + suffix);
            }
        }
    }

    private static void compare(Map<String, List<float[]>> plain, Map<String, List<float[]>> wrapped, String label) {
        require(plain.keySet().equals(wrapped.keySet()), label + " changed the fitted cells");
        plain.forEach((cell, faces) -> RawArchModelLoadingLaunchChecks.same(faces, wrapped.get(cell), label + " " + cell));
    }

    private static Map<String, List<float[]>> checkSelection(Map<Identifier, BakedModel> children,
                                                             boolean shared, String label) throws Exception {
        Map<String, List<float[]>> emitted = new HashMap<>();
        var arch = new ArchRomanesqueBakedModel.ChildModels(ARCH, children::get);
        var alcove = new AlcoveBakedModel.ComponentModels(ALCOVE, children::get);
        String mode = label + (shared ? " shared" : " CPU");
        boolean fittedArch = arch.get("corner_short") != null;
        int crownParts = alcove.forState(AlcovePart.TOP, AlcoveSpan.TRIPLE_LEFT).size();
        require(fittedArch && crownParts == 1,
                mode + " expected a fitted arch and one carved alcove crown. Fitted arch=" + fittedArch
                        + ", alcove parts=" + crownParts);
        emitted.put("arch", checkRelief(arch.get("corner_large_upper"), shared, true, mode + " corner_large_upper"));
        for (var part : List.of(AlcovePart.TOP, AlcovePart.SINGLE)) {
            var crown = alcove.forState(part, AlcoveSpan.TRIPLE_LEFT);
            require(crown.size() == 1, mode + " did not select the fitted alcove " + part);
            emitted.put(part.name(), checkRelief(crown.get(0), shared, false, mode + " triple_top_left " + part));
        }
        return emitted;
    }

    private static List<float[]> checkRelief(BakedModel model, boolean shared, boolean arch, String label) throws Exception {
        require((model instanceof SharedGeometryChildModel) == shared, label + " changed bake mode");
        int front = 0, back = 0;
        for (var quad : model.getQuads(null, null, Random.create(0))) {
            boolean raised = false, reverse = false;
            int[] vertices = quad.getVertexData();
            for (int i = 2; i < 32; i += 8) {
                float z = Float.intBitsToFloat(vertices[i]);
                raised |= z > 1;
                reverse |= z < 0;
            }
            if (raised) front++;
            if (reverse) back++;
        }
        var emitted = RawArchModelLoadingLaunchChecks.emit(model, model.getParticleSprite());
        long emittedFront = emitted.stream().filter(q -> q[5] > 1 || q[10] > 1 || q[15] > 1 || q[20] > 1).count();
        long emittedBack = emitted.stream().filter(q -> q[5] < 0 || q[10] < 0 || q[15] < 0 || q[20] < 0).count();
        require(emittedFront == front && emittedBack == back, label + " changed relief during Fabric emission");
        System.out.println("ERYDON_GOTHIC_RELIEF_FACES " + label + " front=" + front + " back=" + back
                + " emitted=" + emitted.size());
        // The same fitted cells in GothicReliefTest have at least 150 projecting faces per carved side.
        require(front >= 150 && (arch ? back >= 150 : back == 0),
                label + " relief faces front=" + front + " back=" + back);
        return emitted;
    }

    private static void checkStructuralOverride(Map<Identifier, BakedModel> children, Sprite sprite) {
        BakedModel replacement = new BasicBakedModel(List.of(), Map.of(), true, true, true, sprite, null, null);
        children.put(ArchRomanesqueBakedModel.modelId(ARCH, "side_large"), replacement);
        children.put(AlcoveBakedModel.modelId(ALCOVE, "back"), replacement);
        var arch = new ArchRomanesqueBakedModel.ChildModels(ARCH, children::get);
        var alcove = new AlcoveBakedModel.ComponentModels(ALCOVE, children::get);
        require(arch.get("side_large") == replacement && arch.get("corner_short") == null
                        && arch.get("corner_large_upper") == children.get(ArchRomanesqueBakedModel.modelId(ARCH, "corner_large_upper")),
                "A replaced arch jamb must keep the entire multipart assembly");
        var cells = alcove.forState(AlcovePart.TOP, AlcoveSpan.TRIPLE_LEFT);
        require(cells.equals(List.of(replacement, children.get(AlcoveBakedModel.modelId(ALCOVE, "triple_side_left")),
                        children.get(AlcoveBakedModel.modelId(ALCOVE, "triple_top_left")))),
                "A replaced alcove back must keep the entire multipart assembly");
    }

    private static final class Forward extends ForwardingBakedModel {
        Forward(BakedModel child) { wrapped = child; }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
