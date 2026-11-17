package com.oliver.erydon.client.config;

import com.oliver.erydon.client.texturealias.CollectionPackProfile;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Read-only diagnostics; each profile caches one raw-marker read. */
public final class ErydonCollectionStatusScreen extends Screen {
    private final Screen parent;
    private final List<OrderedText> lines = new ArrayList<>();
    private final List<Text> paragraphs = new ArrayList<>();
    private int scroll;

    public ErydonCollectionStatusScreen(Screen parent) {
        super(Text.translatable("screen.erydon_family.pack.title"));
        this.parent = parent;
    }
    private int panelWidth() { return Math.min(520, Math.max(260, width - 24)); }
    private int panelHeight() { return Math.min(360, Math.max(220, height - 24)); }
    private int left() { return (width - panelWidth()) / 2; }
    private int top() { return Math.max(0, (height - panelHeight()) / 2); }
    private int listTop() { return top() + 72; }
    private int listBottom() { return top() + panelHeight() - 43; }
    private int lineHeight() { return textRenderer.fontHeight + 3; }
    private int maxScroll() { return Math.max(0, lines.size() * lineHeight() - (listBottom() - listTop())); }

    @Override protected void init() {
        lines.clear();
        paragraphs.clear();
        paragraph(Text.translatable("screen.erydon_family.pack.help"));
        boolean found = false;
        if (client != null) for (var profile : client.getResourcePackManager().getEnabledProfiles()) {
            if (!(profile instanceof CollectionPackProfile status)) continue;
            var report = status.erydon$collectionStatus();
            if (!report.isCollection()) continue;
            found = true;
            paragraph(profile.getDisplayName());
            paragraph(Text.translatable(report.reason().translationKey()));
            paragraph(Text.translatable("screen.erydon_family.pack.metadata", value(report.release()),
                    value(report.resolution()), value(report.assetGeneration()), value(report.familyGeneration())));
        }
        if (!found) paragraph(Text.translatable("screen.erydon_family.pack.empty"));
        addDrawableChild(new ErydonConfigUi.ScrollBar(left() + panelWidth() - 23,
                listTop(), listBottom() - listTop(), () -> scroll, this::maxScroll,
                value -> scroll = value, lineHeight(), listBottom() - listTop()));
        addDrawableChild(new ErydonConfigUi.Button(left() + 24, top() + panelHeight() - 29,
                panelWidth() - 48, 20, Text.translatable("gui.back"), 34, 262,
                button -> close()).withStyle(ErydonConfigUi.Button.Style.QUIET));
        scroll = MathHelper.clamp(scroll, 0, maxScroll());
    }
    private Text value(Object value) {
        return value == null || value.toString().isBlank() ? Text.translatable("screen.erydon_family.pack.unknown")
                : Text.literal(value.toString());
    }
    private void paragraph(Text text) {
        paragraphs.add(text);
        lines.addAll(textRenderer.wrapLines(text, panelWidth() - 60));
        lines.add(OrderedText.EMPTY);
    }
    @Override public Text getNarratedTitle() {
        var narration = Text.empty().append(title);
        for (Text paragraph : paragraphs) narration.append(". ").append(paragraph);
        return narration;
    }
    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ErydonConfigUi.drawBlackBackground(context, width, height);
        ErydonConfigUi.drawPanelBackground(context, left(), top(), left() + panelWidth(), top() + panelHeight());
        ErydonConfigUi.drawPageTitle(context, title, left() + panelWidth() / 2, top() + ErydonConfigUi.PAGE_TITLE_Y_OFFSET);
        context.enableScissor(left() + 24, listTop(), left() + panelWidth() - 30, listBottom());
        for (int i = 0; i < lines.size(); i++) {
            int y = listTop() + i * lineHeight() - scroll;
            if (y + lineHeight() >= listTop() && y < listBottom())
                context.drawText(textRenderer, lines.get(i), left() + 24, y, ErydonConfigUi.TEXT_COLOR, false);
        }
        context.disableScissor();
        super.render(context, mouseX, mouseY, delta);
    }
    @Override public boolean mouseScrolled(double x, double y, double amount) {
        scroll = MathHelper.clamp(scroll - (int) Math.round(amount * lineHeight() * 3), 0, maxScroll());
        return true;
    }
    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_PAGE_UP -> scroll -= listBottom() - listTop();
            case GLFW.GLFW_KEY_PAGE_DOWN -> scroll += listBottom() - listTop();
            case GLFW.GLFW_KEY_HOME -> scroll = 0;
            case GLFW.GLFW_KEY_END -> scroll = maxScroll();
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        scroll = MathHelper.clamp(scroll, 0, maxScroll());
        return true;
    }
    @Override public void close() { if (client != null) client.setScreen(parent); }
}
