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
    private final List<BodyLine> lines = new ArrayList<>();
    private final List<Text> paragraphs = new ArrayList<>();
    private ErydonTextPanelLayout layout;
    private boolean scrollbarVisible;
    private int scroll;

    public ErydonCollectionStatusScreen(Screen parent) {
        super(Text.translatable("screen.erydon_family.pack.title"));
        this.parent = parent;
    }
    private int panelWidth() { return ErydonConfigUi.panelWidth(width); }
    private int panelHeight() { return layout == null ? ErydonConfigUi.FORM_PANEL_HEIGHT : layout.panelHeight(); }
    private int left() { return ErydonConfigUi.panelLeft(width); }
    private int top() { return ErydonConfigUi.panelTop(height, panelHeight()); }
    private int listTop() { return top() + ErydonTextPanelLayout.CONTENT_TOP; }
    private int listBottom() { return listTop() + layout.viewportHeight(); }
    private int lineHeight() { return ErydonConfigUi.lineHeight(1.0F); }
    private int maxScroll() { return layout == null ? 0 : layout.maxScroll(); }
    private int pageStep() {
        return Math.max(1, layout.viewportHeight() - ErydonTextPanelLayout.INK_ABOVE_DRAW_Y - textRenderer.fontHeight);
    }

    @Override protected void init() {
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
        scrollbarVisible = false;
        measureContent();
        if (maxScroll() > 0) {
            // Reserve a gutter only when the actual text needs to scroll.
            scrollbarVisible = true;
            measureContent();
            addDrawableChild(new ErydonConfigUi.ScrollBar(left() + panelWidth() - 23,
                    listTop(), listBottom() - listTop(), () -> scroll, this::maxScroll,
                    value -> scroll = value, lineHeight(), pageStep()));
        }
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
    }
    private void measureContent() {
        lines.clear();
        int nextY = ErydonTextPanelLayout.INK_ABOVE_DRAW_Y;
        int textWidth = panelWidth() - 48 - (scrollbarVisible ? 12 : 0);
        for (Text paragraph : paragraphs) {
            if (!lines.isEmpty()) nextY += ErydonTextPanelLayout.PARAGRAPH_GAP;
            List<OrderedText> wrapped = ErydonConfigUi.wrapReadable(paragraph, textWidth, 1.0F);
            for (int i = 0; i < wrapped.size(); i++) {
                if (i > 0) nextY += lineHeight() - textRenderer.fontHeight;
                lines.add(new BodyLine(wrapped.get(i), nextY));
                nextY += textRenderer.fontHeight;
            }
        }
        layout = ErydonTextPanelLayout.measure(nextY, ErydonConfigUi.FORM_PANEL_HEIGHT,
                ErydonConfigUi.responsivePanelHeight(height));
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
        int viewportTop = listTop();
        int viewportBottom = listBottom();
        context.enableScissor(left() + 22, viewportTop, left() + panelWidth() - (scrollbarVisible ? 30 : 22), viewportBottom);
        for (BodyLine line : lines) {
            int y = viewportTop + line.offsetY() - scroll;
            if (ErydonTextPanelLayout.showsWholeLine(y, viewportTop, viewportBottom, textRenderer.fontHeight)) {
                context.drawText(textRenderer, line.text(), left() + 24, y, ErydonConfigUi.TEXT_COLOR, false);
            }
        }
        context.disableScissor();
        super.render(context, mouseX, mouseY, delta);
    }
    @Override public boolean mouseScrolled(double x, double y, double amount) {
        scroll = MathHelper.clamp(scroll - (int) Math.round(amount * lineHeight() * 3), 0, maxScroll());
        return true;
    }
    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (maxScroll() == 0) return super.keyPressed(key, scanCode, modifiers);
        switch (key) {
            case GLFW.GLFW_KEY_PAGE_UP -> scroll -= pageStep();
            case GLFW.GLFW_KEY_PAGE_DOWN -> scroll += pageStep();
            case GLFW.GLFW_KEY_HOME -> scroll = 0;
            case GLFW.GLFW_KEY_END -> scroll = maxScroll();
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        scroll = MathHelper.clamp(scroll, 0, maxScroll());
        return true;
    }
    @Override public void close() { if (client != null) client.setScreen(parent); }
    private record BodyLine(OrderedText text, int offsetY) { }
}
