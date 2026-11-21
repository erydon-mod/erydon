package com.oliver.erydon.client.config;

import com.oliver.erydon.ErydonConfig;
import com.oliver.erydon.HighPolishSettings;
import com.oliver.erydon.client.ErydonHighPolish;
import com.oliver.erydon.client.ErydonHighPolishStatus;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Read-only, scrollable saved/startup/runtime details; opening this never applies draft choices. */
final class ErydonHighPolishStatusScreen extends Screen {
    private final Screen parent;
    private final HighPolishSettings draft;
    private int scroll;
    private int maxScroll;
    private List<Text> statusParagraphs;
    private final List<OrderedText> lines = new ArrayList<>();

    ErydonHighPolishStatusScreen(Screen parent, HighPolishSettings draft) {
        super(Text.translatable("screen.erydon.polish.status"));
        this.parent = parent;
        this.draft = draft;
    }

    private int panelWidth() { return Math.min(540, Math.max(260, width - 24)); }
    private int panelHeight() { return Math.max(238, Math.min(400, height - 16)); }
    private int left() { return (width - panelWidth()) / 2; }
    private int top() { return Math.max(0, (height - panelHeight()) / 2); }

    @Override protected void init() {
        // Runtime options are queried on open/resize, never from render or terrain mesh emission.
        statusParagraphs = paragraphs();
        lines.clear();
        for (Text paragraph : statusParagraphs) {
            if (!lines.isEmpty()) lines.add(OrderedText.EMPTY);
            lines.addAll(ErydonConfigUi.wrapReadable(paragraph, panelWidth() - 54, ErydonConfigUi.BODY_TEXT_SCALE));
        }
        addDrawableChild(new ErydonConfigUi.ScrollBar(left() + panelWidth() - 23, top() + 70,
                panelHeight() - 120, () -> scroll, () -> maxScroll, value -> scroll = value,
                ErydonConfigUi.lineHeight(ErydonConfigUi.BODY_TEXT_SCALE), panelHeight() - 120));
        addDrawableChild(new ErydonConfigUi.Button(left() + 20, top() + panelHeight() - 34,
                panelWidth() - 40, 20, Text.translatable("gui.back"), 64, 84, button -> close()));
    }

    private List<Text> paragraphs() {
        var saved = ErydonConfig.clientSettings().highPolish();
        var startup = ErydonHighPolish.activeSettings();
        var runtime = ErydonHighPolishStatus.capture();
        List<Text> result = new ArrayList<>();
        result.add(Text.translatable("option.erydon.polish.status.saved", summary(saved)));
        result.add(Text.translatable("option.erydon.polish.status.startup", summary(startup)));
        if (!draft.equals(saved)) result.add(Text.translatable("option.erydon.polish.status.draft", summary(draft)));
        result.add(Text.translatable("option.erydon.polish.preferences."
                + ErydonHighPolishStatus.preferences(draft, saved, startup).name().toLowerCase(Locale.ROOT)));
        result.add(Text.translatable("option.erydon.polish.status."
                + runtime.state().name().toLowerCase(Locale.ROOT)));
        if (!runtime.detail().isBlank()) result.add(Text.literal(runtime.detail()));
        result.add(Text.translatable("option.erydon.polish.status.scope"));
        result.add(Text.translatable("option.erydon.high_polish.restart"));
        for (String material : HighPolishSettings.MATERIALS) {
            var savedStone = saved.stones().get(material);
            var startupStone = startup.stones().get(material);
            var draftStone = draft.stones().get(material);
            if (savedStone.equals(startupStone) && draftStone.equals(savedStone)) continue;
            result.add(Text.literal(Character.toUpperCase(material.charAt(0)) + material.substring(1)));
            result.add(Text.translatable("option.erydon.polish.status.saved", stoneSummary(savedStone)));
            result.add(Text.translatable("option.erydon.polish.status.startup", stoneSummary(startupStone)));
            if (!draftStone.equals(savedStone))
                result.add(Text.translatable("option.erydon.polish.status.draft", stoneSummary(draftStone)));
        }
        return result;
    }

    private static Text stoneSummary(HighPolishSettings.Stone stone) {
        return Text.translatable("option.erydon.polish.stone_values", finish(stone.base().key()),
                finish(stone.herringbone().key()), finish(stone.weave().key()), finish(stone.inlays().key()));
    }

    private static Text finish(String key) { return Text.translatable("option.erydon.polish." + key); }

    private static Text summary(HighPolishSettings settings) {
        return Text.translatable("option.erydon.polish.status.summary", onOff(settings.enabled()),
                onOff(settings.glazing()), onOff(settings.twoWay()));
    }

    private static Text onOff(boolean value) {
        return Text.translatable(value ? "option.erydon.polish.on" : "option.erydon.polish.off");
    }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ErydonConfigUi.drawBlackBackground(context, width, height);
        int x = left(), y = top(), w = panelWidth(), h = panelHeight();
        ErydonConfigUi.drawPanelBackground(context, x, y, x + w, y + h);
        ErydonConfigUi.drawPageTitle(context, title, x + w / 2, y + ErydonConfigUi.PAGE_TITLE_Y_OFFSET);
        int contentTop = y + 70, contentBottom = y + h - 50;
        int lineHeight = ErydonConfigUi.lineHeight(ErydonConfigUi.BODY_TEXT_SCALE);
        int firstLineY = contentTop + ErydonTextPanelLayout.INK_ABOVE_DRAW_Y;
        int inkBottom = firstLineY + Math.max(0, lines.size() - 1) * lineHeight + textRenderer.fontHeight;
        maxScroll = Math.max(0, inkBottom - contentBottom);
        scroll = Math.min(scroll, maxScroll);
        context.enableScissor(x + 20, contentTop, x + w - 20, contentBottom);
        for (int i = 0; i < lines.size(); i++) {
            int lineY = firstLineY + i * lineHeight - scroll;
            if (ErydonTextPanelLayout.showsWholeLine(lineY, contentTop, contentBottom, textRenderer.fontHeight)) {
                context.drawText(textRenderer, lines.get(i), x + 24, lineY, ErydonConfigUi.TEXT_COLOR, false);
            }
        }
        context.disableScissor();
        super.render(context, mouseX, mouseY, delta);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.round(amount * 24)));
        return true;
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_HOME || keyCode == GLFW.GLFW_KEY_END) {
            scroll = keyCode == GLFW.GLFW_KEY_HOME ? 0 : maxScroll;
            return true;
        }
        int step = switch (keyCode) {
            case GLFW.GLFW_KEY_DOWN -> 24;
            case GLFW.GLFW_KEY_UP -> -24;
            case GLFW.GLFW_KEY_PAGE_UP -> -100;
            case GLFW.GLFW_KEY_PAGE_DOWN -> 100;
            default -> 0;
        };
        if (step != 0) {
            scroll = Math.max(0, Math.min(maxScroll, scroll + step));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public Text getNarratedTitle() {
        if (statusParagraphs == null) statusParagraphs = paragraphs();
        var narration = title.copy();
        for (Text paragraph : statusParagraphs) narration.append(". ").append(paragraph);
        return narration;
    }

    @Override public void close() { if (client != null) client.setScreen(parent); }
}
