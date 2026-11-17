package com.oliver.erydon.client.config;

import com.oliver.erydon.client.FamilyClientPreferences;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** The notice preference is shared with the companion mods in this instance. */
public final class ErydonFamilyConfigScreen extends Screen {
    private final Screen parent;
    private boolean showNotice = FamilyClientPreferences.showResourcePackNotice();
    private boolean saveFailed;

    public ErydonFamilyConfigScreen(Screen parent) {
        super(Text.translatable("screen.erydon.family_preferences.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = ErydonConfigUi.panelLeft(width) + 24;
        int y = ErydonConfigUi.panelTop(height, ErydonConfigUi.FORM_PANEL_HEIGHT);
        int w = ErydonConfigUi.panelWidth(width) - 48;
        addDrawableChild(new ErydonConfigUi.Toggle(x, y + 78, w, 24,
                Text.translatable("option.erydon.family.pack_notice"),
                Text.translatable("option.erydon.family.pack_notice.description"),
                () -> showNotice, value -> showNotice = value));
        int bottom = y + ErydonConfigUi.FORM_PANEL_HEIGHT - 29;
        addDrawableChild(new ErydonConfigUi.Button(x, bottom, (w - 8) / 2, 20,
                Text.translatable("gui.cancel"), 146, 172, button -> close()));
        addDrawableChild(new ErydonConfigUi.Button(x + (w + 8) / 2, bottom, (w - 8) / 2, 20,
                Text.translatable("gui.done"), 188, 306, button -> {
                    if (FamilyClientPreferences.saveResourcePackNotice(showNotice)) close();
                    else saveFailed = true;
                }).withStyle(ErydonConfigUi.Button.Style.PRIMARY));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ErydonConfigUi.drawBlackBackground(context, width, height);
        int left = ErydonConfigUi.panelLeft(width);
        int top = ErydonConfigUi.panelTop(height, ErydonConfigUi.FORM_PANEL_HEIGHT);
        int w = ErydonConfigUi.panelWidth(width);
        ErydonConfigUi.drawPanelBackground(context, left, top, left + w, top + ErydonConfigUi.FORM_PANEL_HEIGHT);
        ErydonConfigUi.drawPageTitle(context, title, left + w / 2, top + ErydonConfigUi.PAGE_TITLE_Y_OFFSET);
        ErydonConfigUi.drawWrappedScaledText(context,
                Text.translatable("option.erydon.family.pack_notice.description"), left + 24, top + 113,
                w - 48, 5, ErydonConfigUi.DESCRIPTION_TEXT_SCALE, ErydonConfigUi.MUTED_TEXT_COLOR);
        if (saveFailed) ErydonConfigUi.drawStatusStrip(context,
                Text.translatable("message.erydon.config.status.save_failed"), left + 24,
                top + ErydonConfigUi.FORM_PANEL_HEIGHT - 52, w - 48, ErydonConfigUi.StatusTone.ERROR);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public void close() { if (client != null) client.setScreen(parent); }
}
