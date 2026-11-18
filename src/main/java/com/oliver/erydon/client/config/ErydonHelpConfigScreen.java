package com.oliver.erydon.client.config;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public final class ErydonHelpConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 27;
    private static final int BUTTON_HEIGHT = 20;
    private static final List<Link> LINKS = List.of(
            new Link("guides", ErydonLinks.GUIDES), new Link("shader_guide", ErydonLinks.SHADERS),
            new Link("support", ErydonLinks.SUPPORT), new Link("report_github", ErydonLinks.ISSUES),
            new Link("join_community", ErydonLinks.COMMUNITY), new Link("axiom_tools", ErydonLinks.AXIOM),
            new Link("resource_pack_32x", ErydonLinks.PACK_32X), new Link("resource_pack_64x", ErydonLinks.PACK_64X),
            new Link("themelios", ErydonLinks.THEMELIOS), new Link("daedalon", ErydonLinks.DAEDALON),
            new Link("metrakron", ErydonLinks.METRAKRON), new Link("lithotheca_soon", null),
            new Link("ask_glaux", ErydonLinks.ASK), new Link("stone_atlas", ErydonLinks.ATLAS),
            new Link("mod_menu_guide", ErydonLinks.MOD_MENU), new Link("website", ErydonLinks.WEBSITE));
    private final Screen parent;
    private final List<ErydonConfigUi.Button> links = new ArrayList<>();
    private int scroll;

    public ErydonHelpConfigScreen(Screen parent) {
        super(Text.translatable("screen.erydon.help.title"));
        this.parent = parent;
    }

    private int panelHeight() { return Math.min(340, Math.max(188, height - 32)); }
    private int top() { return ErydonConfigUi.panelTop(height, panelHeight()); }
    private int listTop() { return top() + 70; }
    private int listBottom() { return top() + panelHeight() - 44; }
    private int maxScroll() { return Math.max(0, ((LINKS.size() + 1) / 2) * ROW_HEIGHT - (listBottom() - listTop())); }

    @Override
    protected void init() {
        links.clear();
        int left = ErydonConfigUi.panelLeft(width);
        int w = (ErydonConfigUi.panelWidth(width) - 68) / 2;
        for (int i = 0; i < LINKS.size(); i++) {
            Link link = LINKS.get(i);
            var button = new ErydonConfigUi.Button(left + 24 + (i % 2) * (w + 8), listTop(), w, BUTTON_HEIGHT,
                    Text.translatable("button.erydon." + link.key()), 64, 84,
                    pressed -> {
                        if (link.url() != null) ConfirmLinkScreen.open(link.url(), this, false);
                    });
            button.setTooltip(Tooltip.of(link.url() == null
                    ? Text.translatable("screen.erydon.help.lithotheca_soon")
                    : Text.literal(link.url())));
            links.add(addDrawableChild(button));
        }
        addDrawableChild(new ErydonConfigUi.ScrollBar(left + ErydonConfigUi.panelWidth(width) - 24,
                listTop(), listBottom() - listTop(), () -> scroll, this::maxScroll,
                this::setScroll, ROW_HEIGHT, Math.max(ROW_HEIGHT, listBottom() - listTop())));
        addDrawableChild(new ErydonConfigUi.Button(left + 24, top() + panelHeight() - 29,
                ErydonConfigUi.panelWidth(width) - 48, 20, Text.translatable("gui.back"), 34, 262,
                button -> close()).withStyle(ErydonConfigUi.Button.Style.QUIET));
        setScroll(scroll);
    }

    private void setScroll(int requested) {
        scroll = MathHelper.clamp(requested, 0, maxScroll());
        for (int i = 0; i < links.size(); i++) {
            var button = links.get(i);
            button.setY(listTop() + (i / 2) * ROW_HEIGHT - scroll);
            button.visible = button.getY() >= listTop() && button.getY() + button.getHeight() <= listBottom();
            button.active = button.visible && LINKS.get(i).url() != null;
            if (!button.visible && getFocused() == button) setFocused(null);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ErydonConfigUi.drawBlackBackground(context, width, height);
        int left = ErydonConfigUi.panelLeft(width), w = ErydonConfigUi.panelWidth(width);
        ErydonConfigUi.drawPanelBackground(context, left, top(), left + w, top() + panelHeight());
        ErydonConfigUi.drawPageTitle(context, title, left + w / 2, top() + ErydonConfigUi.PAGE_TITLE_Y_OFFSET);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override public boolean mouseScrolled(double x, double y, double amount) {
        setScroll(scroll - (int) Math.round(amount * ROW_HEIGHT));
        return true;
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        switch (key) {
            // Overlap one button height so a button crossing the viewport boundary remains reachable.
            case GLFW.GLFW_KEY_PAGE_UP -> setScroll(scroll - Math.max(1, listBottom() - listTop() - BUTTON_HEIGHT));
            case GLFW.GLFW_KEY_PAGE_DOWN -> setScroll(scroll + Math.max(1, listBottom() - listTop() - BUTTON_HEIGHT));
            case GLFW.GLFW_KEY_HOME -> setScroll(0);
            case GLFW.GLFW_KEY_END -> setScroll(maxScroll());
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        return true;
    }

    @Override public void close() { if (client != null) client.setScreen(parent); }
    private record Link(String key, String url) { }
}
