package com.oliver.erydon.command;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.oliver.erydon.Erydon;
import com.oliver.erydon.util.ClusterRecalcSupport;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructurePlacementData;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Keep the exact template used for the warning until that placement is confirmed. */
record ErydonBlockTypeShowcase(StructureTemplate template, int displayCount) implements ShowcasePlacementPlan {
    enum Style {
        GEORGIAN("georgian", 29, 12, 21, 9),
        GOTHIC("gothic", 21, 17, 25, 6);

        final String key;
        final int width, height, depth, displays;
        private final Identifier id;

        Style(String key, int width, int height, int depth, int displays) {
            this.key = key;
            this.width = width;
            this.height = height;
            this.depth = depth;
            this.displays = displays;
            this.id = new Identifier(Erydon.MOD_ID, "showcase/blocktypes/" + key);
        }

        Text title() {
            return Text.translatable("showcase.erydon.blocktypes." + key + ".name");
        }

        ErydonBlockTypeShowcase prepare(ServerWorld world, int floorY) throws CommandSyntaxException {
            StructureTemplate structure = world.getStructureTemplateManager().getTemplate(id).orElse(null);
            // Missing registry entries decode as air. Reject a stale or incomplete template
            // before offering to clear any space, including after a data pack reload.
            var placement = new StructurePlacementData();
            if (structure == null || structure.getSize().getX() != width || structure.getSize().getY() != height
                    || structure.getSize().getZ() != depth
                    || !structure.getInfosForBlock(BlockPos.ORIGIN, placement, Blocks.AIR).isEmpty()
                    || structure.getInfosForBlock(BlockPos.ORIGIN, placement, Blocks.DARK_OAK_SIGN).size() != displays + 1) {
                throw new SimpleCommandExceptionType(Text.translatable(
                        "showcase.erydon.blocktypes.unavailable", title())).create();
            }
            if (floorY < world.getBottomY() || floorY + height > world.getTopY()) {
                throw BlockPosArgumentType.OUT_OF_WORLD_EXCEPTION.create();
            }
            return new ErydonBlockTypeShowcase(structure, displays);
        }
    }

    @Override public int width() { return template.getSize().getX(); }
    @Override public int height() { return template.getSize().getY(); }
    @Override public int depth() { return template.getSize().getZ(); }

    @Override
    public void place(ServerWorld world, BlockPos origin) {
        var placement = new StructurePlacementData().setIgnoreEntities(true).setPlaceFluids(true).setUpdateNeighbors(true);
        if (!template.place(world, origin, origin, placement, world.getRandom(), Block.NOTIFY_ALL)) {
            throw new IllegalStateException("Could not place block showcase at " + origin);
        }
        ClusterRecalcSupport.scanBox(world, new ClusterRecalcSupport.Box(
                origin.getX(), origin.getY(), origin.getZ(),
                origin.getX() + width() - 1, origin.getY() + height() - 1, origin.getZ() + depth() - 1));
    }
}
