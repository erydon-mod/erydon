package com.oliver.erydon.client.model;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.GeorgianWallOblique;
import com.oliver.erydon.block.GeorgianWallPierFooting;
import com.oliver.erydon.block.GeorgianWallSlopeResolver;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

public final class GeorgianWallSlopeModelLoadingPlugin
        implements PreparableModelLoadingPlugin<GeorgianWallSlopeModelLoadingPlugin.WallModels> {
    private static final Identifier SHALLOW_UPPER_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_27_upper.json"
    );
    private static final Identifier SHALLOW_LOWER_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_27_lower.json"
    );
    private static final Identifier SHALLOW_UPPER_OFFRAMP_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_27_upper_offramp.json"
    );
    private static final Identifier SHALLOW_LOWER_ONRAMP_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_27_lower_onramp.json"
    );
    private static final Identifier STEEP_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_45.json"
    );
    private static final Identifier STEEP_ONRAMP_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_45_onramp.json"
    );
    private static final Identifier STEEP_OFFRAMP_MODEL = new Identifier(
            Erydon.MOD_ID,
            "authoring_models/block/wall/georgian/wall_georgian_45_offramp.json"
    );
    private static final Identifier FLAT_SIDE_MODEL = new Identifier(
            Erydon.MOD_ID,
            "models/block/wall/georgian/wall_georgian_side.json"
    );
    private static final Identifier FLAT_DIAGONAL_MODEL = new Identifier(
            Erydon.MOD_ID, "models/block/wall/georgian/wall_georgian_side_diagonal.json");
    private static final Identifier POST_MODEL = new Identifier(
            Erydon.MOD_ID, "models/block/wall/georgian/wall_georgian_post.json");
    private static final Identifier PIER_MODEL = new Identifier(
            Erydon.MOD_ID, "models/block/wall/georgian/wall_georgian_pier.json");
    private static final Identifier PIER_STUB_MODEL = new Identifier(
            Erydon.MOD_ID, "models/block/wall/georgian/wall_georgian_pier_stub.json");
    private static final Identifier MODEL_PHASE = new Identifier(
            Erydon.MOD_ID,
            "georgian_wall_slope"
    );

    public record WallModels(GeorgianWallRenderMeshes meshes, PreparedModels custom) {}

    public static CompletableFuture<WallModels> load(ResourceManager resourceManager, Executor executor) {
        return CompletableFuture.supplyAsync(() -> {
            // Keep authored geometry overrides working. Texture-only packs use the native mesh.
            for (Identifier id : new Identifier[]{SHALLOW_UPPER_MODEL, SHALLOW_LOWER_MODEL,
                    SHALLOW_LOWER_ONRAMP_MODEL, SHALLOW_UPPER_OFFRAMP_MODEL, STEEP_MODEL, STEEP_ONRAMP_MODEL,
                    STEEP_OFFRAMP_MODEL, FLAT_SIDE_MODEL, FLAT_DIAGONAL_MODEL, POST_MODEL, PIER_MODEL, PIER_STUB_MODEL}) {
                if (resourceManager.getAllResources(id).size() > 1) {
                    return new WallModels(null, customModels(resourceManager));
                }
            }
            return new WallModels(new GeorgianWallRenderMeshes(), null);
        }, executor);
    }

    private static PreparedModels customModels(ResourceManager resourceManager) {
        return new PreparedModels(
                loadModel(resourceManager, SHALLOW_UPPER_MODEL),
                loadModel(resourceManager, SHALLOW_LOWER_MODEL),
                loadModel(resourceManager, SHALLOW_LOWER_ONRAMP_MODEL),
                loadModel(resourceManager, SHALLOW_UPPER_OFFRAMP_MODEL),
                loadModel(resourceManager, STEEP_MODEL),
                loadModel(resourceManager, STEEP_ONRAMP_MODEL),
                loadModel(resourceManager, STEEP_OFFRAMP_MODEL),
                loadModel(resourceManager, FLAT_SIDE_MODEL),
                loadModel(resourceManager, FLAT_DIAGONAL_MODEL),
                loadModel(resourceManager, POST_MODEL),
                loadModel(resourceManager, PIER_MODEL),
                loadModel(resourceManager, PIER_STUB_MODEL)
        );
    }

    private static GeorgianWallSlopeGeometry loadModel(ResourceManager resourceManager, Identifier id) {
        try {
            GeorgianWallSlopeGeometry geometry = GeorgianWallSlopeGeometry.load(resourceManager, id);
            Erydon.LOGGER.info(
                    "[{}] Loaded {} Georgian wall slope surfaces from {}.",
                    Erydon.MOD_ID,
                    geometry.surfaceCount(),
                    id
            );
            return geometry;
        } catch (IOException exception) {
            Erydon.LOGGER.error(
                    "[{}] Failed to load Georgian wall slope model {}.",
                    Erydon.MOD_ID,
                    id,
                    exception
            );
            return null;
        }
    }

    @Override
    public void onInitializeModelLoader(WallModels data, ModelLoadingPlugin.Context context) {
        context.modifyModelAfterBake().addPhaseOrdering(ModelModifier.WRAP_LAST_PHASE, MODEL_PHASE);
        context.modifyModelAfterBake().addPhaseOrdering(
                MODEL_PHASE,
                SynapheiaModelLoadingPlugin.CTM_PHASE
        );
        context.modifyModelAfterBake().register(MODEL_PHASE, (model, modificationContext) -> {
            Identifier id = modificationContext.id();
            if (!(id instanceof ModelIdentifier modelId)
                    || !Erydon.MOD_ID.equals(modelId.getNamespace())
                    || !isGeorgianWall(modelId.getPath())) {
                return model;
            }
            return new GeorgianWallSlopeBakedModel(model, data.custom(), data.meshes());
        });
    }

    static boolean isGeorgianWall(String path) {
        return path != null && path.endsWith("_wall_georgian");
    }

    public static final class PreparedModels {
        private final GeorgianWallSlopeGeometry shallowUpper;
        private final GeorgianWallSlopeGeometry shallowLower;
        private final GeorgianWallSlopeGeometry shallowLowerOnramp;
        private final GeorgianWallSlopeGeometry shallowUpperOfframp;
        private final GeorgianWallSlopeGeometry steep;
        private final GeorgianWallSlopeGeometry steepOnramp;
        private final GeorgianWallSlopeGeometry steepOfframp;
        private final GeorgianWallSlopeGeometry[] flatSideArms;
        private final GeorgianWallSlopeGeometry[] diagonalArms;
        final GeorgianWallSlopeGeometry.PreparedArm[] obliqueArms;
        final GeorgianWallSlopeGeometry columnEnd;
        final GeorgianWallSlopeGeometry post;
        final GeorgianWallSlopeGeometry pier;
        final GeorgianWallSlopeGeometry pierStub;
        private final ConcurrentHashMap<GeorgianWallPierFooting, GeorgianWallSlopeGeometry[]> seatedPiers = new ConcurrentHashMap<>();
        private final GeorgianWallSlopeGeometry steepAroundPier;
        private final GeorgianWallSlopeGeometry lowerAroundPier;
        private final GeorgianWallSlopeGeometry upperAroundPier;
        final GeorgianWallSlopeGeometry landingFiller;
        private final GeorgianWallSlopeGeometry shallowUphillArm;
        private final GeorgianWallSlopeGeometry shallowDownhillArm;
        private final GeorgianWallSlopeGeometry steepUphillArm;
        private final GeorgianWallSlopeGeometry steepDownhillArm;

        PreparedModels(GeorgianWallSlopeGeometry shallowUpper,
                               GeorgianWallSlopeGeometry shallowLower,
                               GeorgianWallSlopeGeometry shallowLowerOnramp,
                               GeorgianWallSlopeGeometry shallowUpperOfframp,
                               GeorgianWallSlopeGeometry steep,
                               GeorgianWallSlopeGeometry steepOnramp,
                               GeorgianWallSlopeGeometry steepOfframp,
                               GeorgianWallSlopeGeometry flatSide,
                               GeorgianWallSlopeGeometry diagonalSide,
                               GeorgianWallSlopeGeometry post,
                               GeorgianWallSlopeGeometry pier,
                               GeorgianWallSlopeGeometry pierStub) {
            this.shallowUpper = shallowUpper;
            this.shallowLower = shallowLower;
            this.shallowLowerOnramp = shallowLowerOnramp;
            this.shallowUpperOfframp = shallowUpperOfframp;
            this.steep = steep;
            this.steepOnramp = steepOnramp;
            this.steepOfframp = steepOfframp;
            this.flatSideArms = levelArms(flatSide, false);
            this.diagonalArms = levelArms(diagonalSide, true);
            this.obliqueArms = flatSide == null ? null : new GeorgianWallSlopeGeometry.PreparedArm[8];
            if (flatSide != null) {
                for (var arm : GeorgianWallOblique.values()) obliqueArms[arm.ordinal()] = flatSide.prepareOblique(arm);
            }
            this.columnEnd = flatSide == null ? null : flatSide.columnEnd();
            this.post = post;
            this.pier = pier;
            this.pierStub = pierStub;
            this.steepAroundPier = steep == null ? null : steep.withoutCentreBaluster();
            this.lowerAroundPier = shallowLower == null ? null : shallowLower.withoutCentreBaluster();
            this.upperAroundPier = shallowUpper == null ? null : shallowUpper.withoutCentreBaluster();
            this.landingFiller = shallowUpperOfframp == null ? null : shallowUpperOfframp.landingFiller();
            this.shallowUphillArm = inclineArm(shallowLowerOnramp, true, true);
            this.shallowDownhillArm = inclineArm(shallowUpperOfframp, false, true);
            this.steepUphillArm = inclineArm(steepOnramp, true, false);
            this.steepDownhillArm = inclineArm(steepOfframp, false, false);
        }

        private static GeorgianWallSlopeGeometry[] levelArms(GeorgianWallSlopeGeometry model,
                                                             boolean diagonal) {
            if (model == null) return new GeorgianWallSlopeGeometry[4];
            return new GeorgianWallSlopeGeometry[] {
                    model.levelArm(diagonal, -4), model.levelArm(diagonal, 0), model.levelArm(diagonal, 4),
                    model.levelArm(diagonal, 0, true)};
        }

        GeorgianWallSlopeGeometry levelArm(boolean diagonal, int centreRise, boolean throughFlight) {
            int index = throughFlight && centreRise == 0 ? 3 : 1 + centreRise / 4;
            return (diagonal ? diagonalArms : flatSideArms)[index];
        }

        private static GeorgianWallSlopeGeometry inclineArm(GeorgianWallSlopeGeometry model,
                                                           boolean uphill, boolean shallow) {
            return model == null ? null : model.inclineArm(uphill, shallow);
        }

        GeorgianWallSlopeGeometry inclineArm(GeorgianWallSlopeResolver.Mode mode, boolean uphill) {
            if (mode.profile() == GeorgianWallSlopeResolver.Profile.SHALLOW_27) {
                return uphill ? shallowUphillArm : shallowDownhillArm;
            }
            return uphill ? steepUphillArm : steepDownhillArm;
        }

        boolean hasJunctionComponents() {
            return post != null && flatSideArms[1] != null && diagonalArms[1] != null
                    && shallowUphillArm != null && shallowDownhillArm != null
                    && steepUphillArm != null && steepDownhillArm != null;
        }

        GeorgianWallSlopeGeometry throughPier(GeorgianWallSlopeResolver.Mode mode) {
            if (mode.profile() == GeorgianWallSlopeResolver.Profile.STEEP_45) return steepAroundPier;
            return mode.part() == GeorgianWallSlopeResolver.Part.UPPER ? upperAroundPier : lowerAroundPier;
        }

        GeorgianWallSlopeGeometry seatedPier(GeorgianWallPierFooting footing, int rise) {
            if (footing.rise() == 0 && footing.highEdge() >= rise / 16F) return pier;
            GeorgianWallSlopeGeometry[] heights = seatedPiers.computeIfAbsent(footing, support ->
                    new GeorgianWallSlopeGeometry[]{pier.seatedPier(support, -4), pier.seatedPier(support, 0),
                            pier.seatedPier(support, 4)});
            return heights[1 + rise / 4];
        }

        GeorgianWallSlopeGeometry forMode(GeorgianWallSlopeResolver.Mode mode) {
            if (!mode.isSlope()) {
                return null;
            }
            if (mode.profile() == GeorgianWallSlopeResolver.Profile.STEEP_45) {
                return switch (mode.variant()) {
                    case ONRAMP -> steepOnramp;
                    case OFFRAMP -> steepOfframp;
                    case REGULAR -> steep;
                };
            }

            return switch (mode.part()) {
                case UPPER -> mode.variant() == GeorgianWallSlopeResolver.Variant.OFFRAMP
                        ? shallowUpperOfframp
                        : shallowUpper;
                case LOWER -> mode.variant() == GeorgianWallSlopeResolver.Variant.ONRAMP
                        ? shallowLowerOnramp
                        : shallowLower;
                case NONE -> null;
            };
        }
    }
}
