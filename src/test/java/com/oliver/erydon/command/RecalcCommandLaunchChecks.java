package com.oliver.erydon.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import com.oliver.erydon.ErydonConfig;
import net.minecraft.server.command.CommandOutput;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static net.minecraft.server.command.CommandManager.literal;

/** Exercises the registered syntax and queue against the column probe's in-memory world. */
public final class RecalcCommandLaunchChecks {
    private RecalcCommandLaunchChecks() {}

    public static void selectColumns(ServerWorld world) throws Exception {
        var dispatcher = new CommandDispatcher<ServerCommandSource>();
        dispatcher.register(literal("erydon").then(ErydonRecalcCommand.createRecalcCommand(false)));
        dispatcher.register(ErydonRecalcCommand.createRecalcCommand(true));
        var source = new ServerCommandSource(CommandOutput.DUMMY, Vec3d.ZERO, Vec2f.ZERO, world,
                2, "operator", Text.literal("operator"), null, null) {
            Text feedback;
            @Override public void sendFeedback(Supplier<Text> message, boolean broadcast) { feedback = message.get(); }
        };
        require(!dispatcher.getRoot().getChild("recalc").canUse(source.withLevel(1)), "Lost level 2 requirement");
        Set<String> expected = Set.of("alcoves", "arches", "ceilings", "chimneys", "columns", "cornices", "covers",
                "ektabron", "lights", "spiral_stairs", "surrounds", "walls", "windows");
        for (String prefix : new String[] {"erydon recalc ", "recalc "}) {
            require(dispatcher.execute(prefix + "list", source) == 1, "Missing type list");
            Set<String> choices = new HashSet<>();
            for (Text part : source.feedback.getSiblings()) {
                ClickEvent click = part.getStyle().getClickEvent();
                if (click == null) continue;
                require(click.getAction() == ClickEvent.Action.SUGGEST_COMMAND, "Click ran a command");
                require(click.getValue().startsWith("/" + prefix) && click.getValue().endsWith(" "), "Bad prefix");
                choices.add(click.getValue().substring(1 + prefix.length()).trim());
            }
            require(choices.equals(expected), "Wrong clickable types " + choices);
            require(suggestions(dispatcher, source, prefix).containsAll(expected), "Missing type suggestions");
            for (String type : choices) {
                require(suggestions(dispatcher, source, prefix + type + " ")
                        .equals(Set.of("here", "radius", "chunk", "box")), "Wrong areas for " + type);
            }
        }
        for (String suffix : new String[] {"", "here", "chunk", "radius 1", "box ~ ~ ~ ~ ~ ~",
                "windows chunk", "walls radius 2", "arches here", "columns"}) {
            require(dispatcher.execute(("recalc " + suffix).trim(), source) == 1, "Failed to queue " + suffix);
            require(dispatcher.execute("erydon recalc cancel", source) == 1, "Could not cancel " + suffix);
        }
        int max = ErydonConfig.recalcMaxRadius();
        require(dispatcher.execute("recalc windows radius " + (max + 1), source) == 0, "Ignored radius limit");
        require(dispatcher.execute("recalc columns box 0 0 0 0 0 " + (2 * max + 1), source) == 0,
                "Accepted an oversized box");
        require(dispatcher.execute("recalc windows box ~ ~ ~ ~ ~ ~" + (2 * max), source) == 1,
                "Rejected the largest allowed side");
        require(dispatcher.execute("recalc cancel", source) == 1, "Failed to cancel the boundary case");
        require(dispatcher.execute("erydon recalc columns box 1 3 2 ~ ~3 ~1", source) == 1,
                "Reversed corners or relative coordinates failed");
        ErydonRecalcCommand.tickQueuedScan();
        ErydonRecalcCommand.tickQueuedScan();
        require(dispatcher.execute("recalc cancel", source) == 0, "Selection did not finish");
    }

    private static Set<String> suggestions(CommandDispatcher<ServerCommandSource> dispatcher,
                                           ServerCommandSource source, String command) throws Exception {
        return dispatcher.getCompletionSuggestions(dispatcher.parse(command, source)).get().getList().stream()
                .map(Suggestion::getText).collect(Collectors.toSet());
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
