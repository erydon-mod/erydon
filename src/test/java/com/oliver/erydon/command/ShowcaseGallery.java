package com.oliver.erydon.command;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.oliver.erydon.util.ClusterRecalcSupport;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandOutput;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureTemplate;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Supplier;

/** Opt-in authoring tool. Only writes to the disposable gallery, never to source resources. */
public final class ShowcaseGallery implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::build);
    }

    private void build(MinecraftServer server) {
        try {
            var world = server.getOverworld();
            for (var style : ErydonBlockTypeShowcase.Style.values()) {
                generate(world, new BlockPos(8 + 48 * style.ordinal(), 4, 8), style);
            }
            Files.writeString(Path.of("verified.txt"), "Both showcase templates verified.\n");
        } catch (Exception error) {
            throw new IllegalStateException("Could not generate the showcase templates", error);
        } finally {
            server.stop(false);
        }
    }

    private static void generate(ServerWorld world, BlockPos origin, ErydonBlockTypeShowcase.Style style) throws Exception {
        var design = ShowcaseLayouts.design(style);
        var size = new BlockPos(style.width, style.height, style.depth);
        var end = origin.add(size).add(-1, -1, -1);
        clear(world, origin, end);
        // Put full supports in first. The same cluster pass runs after a command placement.
        for (boolean solid : new boolean[]{true, false}) {
            design.cells.forEach((offset, state) -> {
                BlockPos pos = origin.add(offset);
                if (state.isOpaqueFullCube(world, pos) == solid) world.setBlockState(pos, state, Block.NOTIFY_ALL);
            });
        }
        var result = ClusterRecalcSupport.scanBox(world, new ClusterRecalcSupport.Box(
                origin.getX(), origin.getY(), origin.getZ(), end.getX(), end.getY(), end.getZ()));
        System.out.println(style + " " + result);
        if (result.skippedClusters() != 0 || result.unloadedChunks() != 0) throw new AssertionError(result);
        design.labels.forEach((offset, label) -> {
            var sign = (SignBlockEntity) world.getBlockEntity(origin.add(offset));
            SignText text = new SignText().withColor(DyeColor.YELLOW).withGlowing(true);
            String prefix = "showcase.erydon.blocktypes." + style.key + "." + label;
            int lines = switch (label) {
                case "title", "ceiling", "grand" -> 3;
                case "window" -> style == ErydonBlockTypeShowcase.Style.GEORGIAN ? 3 : 2;
                case "surround" -> style == ErydonBlockTypeShowcase.Style.GOTHIC ? 3 : 2;
                default -> 2;
            };
            for (int i = 1; i <= lines; i++) {
                int row = lines == 2 ? i : i - 1;
                text = text.withMessage(row, Text.translatable(prefix + ".line" + i));
            }
            sign.setText(text, true);
            sign.setText(text, false);
            sign.markDirty();
        });
        var template = new StructureTemplate();
        template.saveFromWorld(world, origin, size, false, Blocks.AIR);
        NbtIo.writeCompressed(template.writeNbt(new NbtCompound()), Path.of(style.key + ".nbt").toFile());
        verify(world, origin, design);
        BlockPos copy = origin.add(0, 0, 48);
        clear(world, copy, end.add(0, 0, 48));
        placeByCommand(world, copy, style);
        verify(world, copy, design);
        export(world, copy, design, style);
        System.out.println(style + " verified " + design.cells.size() + " blocks and " + design.labels.size() + " signs");
    }

    private static void placeByCommand(ServerWorld world, BlockPos origin, ErydonBlockTypeShowcase.Style style)
            throws Exception {
        // Load the exported file back through Minecraft. Only the disposable server's in-memory
        // copy is replaced, so a new design can be tested before it is added to the source tree.
        var manager = world.getStructureTemplateManager();
        var template = manager.getTemplateOrBlank(new Identifier("erydon", "showcase/blocktypes/" + style.key));
        template.readNbt(Registries.BLOCK.getReadOnlyWrapper(), NbtIo.readCompressed(Path.of(style.key + ".nbt").toFile()));
        var server = world.getServer();
        var dispatcher = server.getCommandManager().getDispatcher();
        var player = new ServerPlayerEntity(server, world, new GameProfile(UUID.randomUUID(), "Visitor"));
        var source = new ServerCommandSource(CommandOutput.DUMMY, Vec3d.of(origin.add(-1, 0, -1)), Vec2f.ZERO,
                world, 2, "Visitor", Text.literal("Visitor"), server, player) {
            String suggestion;
            @Override public void sendFeedback(Supplier<Text> message, boolean broadcast) {
                var click = message.get().getStyle().getClickEvent();
                if (click != null && click.getAction() == ClickEvent.Action.SUGGEST_COMMAND) suggestion = click.getValue();
            }
        };
        world.setBlockState(origin, Blocks.GOLD_BLOCK.getDefaultState());
        String base = "erydon showcase blocktypes " + style.key;
        if (dispatcher.execute(base, source) != style.displays || source.suggestion == null
                || !source.suggestion.matches("/" + base + " [1-9][0-9]")) {
            throw new AssertionError("Missing confirmation for " + base);
        }
        String confirmation = source.suggestion.substring(1);
        String other = style == ErydonBlockTypeShowcase.Style.GOTHIC ? "georgian" : "gothic";
        try {
            dispatcher.execute(confirmation.replace(style.key, other), source);
            throw new AssertionError("Accepted a confirmation for the wrong showcase");
        } catch (CommandSyntaxException expected) {
            if (!world.getBlockState(origin).isOf(Blocks.GOLD_BLOCK)) throw new AssertionError("Premature placement");
        }
        if (dispatcher.execute(confirmation, source) != style.displays) throw new AssertionError("Wrong display count");
    }

    private static void clear(ServerWorld world, BlockPos min, BlockPos max) {
        for (BlockPos pos : BlockPos.iterate(min, max)) world.setBlockState(pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
    }

    private static void verify(ServerWorld world, BlockPos origin, ShowcaseLayouts design) {
        design.cells.forEach((offset, expected) -> {
            BlockPos pos = origin.add(offset);
            BlockState found = world.getBlockState(pos);
            if (found.getBlock() != expected.getBlock() || !found.canPlaceAt(world, pos)) {
                throw new AssertionError("At " + offset + " expected " + expected + " but found " + found);
            }
            if (design.labels.containsKey(offset)) {
                var sign = (SignBlockEntity) world.getBlockEntity(pos);
                if (sign.getText(true).getMessage(1, false).getString().isEmpty()
                        || !sign.getText(true).getMessage(1, false).equals(sign.getText(false).getMessage(1, false))) {
                    throw new AssertionError("Missing sign label at " + pos);
                }
            }
        });
    }

    // Preserve local origins and block states alongside the outline boxes for offline previews.
    private static void export(ServerWorld world, BlockPos origin, ShowcaseLayouts design, ErydonBlockTypeShowcase.Style style)
            throws IOException {
        var lines = new StringBuilder();
        design.cells.forEach((offset, expected) -> {
            var pos = origin.add(offset);
            var state = world.getBlockState(pos);
            var name = BlockArgumentParser.stringifyBlockState(state);
            state.getOutlineShape(world, pos).forEachBox((a, b, c, d, e, f) -> {
                int x = offset.getX(), y = offset.getY(), z = offset.getZ();
                lines.append(name).append('\t').append(x + a).append('\t').append(y + b).append('\t').append(z + c)
                        .append('\t').append(x + d).append('\t').append(y + e).append('\t').append(z + f)
                        .append('\t').append(x).append('\t').append(y).append('\t').append(z).append('\n');
            });
        });
        Files.writeString(Path.of(style.key + ".tsv"), lines.toString());
    }
}
