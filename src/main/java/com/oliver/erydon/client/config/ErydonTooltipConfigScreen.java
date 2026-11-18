package com.oliver.erydon.client.config;

import com.oliver.erydon.ErydonConfig;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.function.IntConsumer;

public final class ErydonTooltipConfigScreen extends Screen {
    private final Screen parent;
    private boolean tooltipsEnabled;
    private int tooltipDelayMs;
    private TooltipDelaySlider tooltipDelaySlider;
    private boolean saveFailed;

    public ErydonTooltipConfigScreen(Screen parent) {
        this(parent, ErydonConfig.tooltipsEnabled(), ErydonConfig.tooltipDelayMs());
    }

    private ErydonTooltipConfigScreen(Screen parent, boolean tooltipsEnabled, int tooltipDelayMs) {
        super(Text.translatable("screen.erydon.tooltips.title"));
        this.parent = parent;
        this.tooltipsEnabled = tooltipsEnabled;
        this.tooltipDelayMs = ErydonConfig.clampTooltipDelay(tooltipDelayMs);
    }

    @Override
    protected void init() {
        int panelLeft = ErydonConfigUi.panelLeft(width);
        int panelTop = ErydonConfigUi.panelTop(height, ErydonConfigUi.FORM_PANEL_HEIGHT);
        int contentLeft = panelLeft + 24;
        int contentWidth = ErydonConfigUi.panelWidth(width) - 48;
        int buttonY = panelTop + ErydonConfigUi.FORM_PANEL_HEIGHT - 29;
        int buttonWidth = (contentWidth - 16) / 3;

        var toggleButton = addDrawableChild(new ErydonConfigUi.Button(
                contentLeft,
                panelTop + 78,
                112,
                20,
                Text.translatable(tooltipsEnabled ? "button.erydon.tooltips_on" : "button.erydon.tooltips_off"),
                64,
                84,
                button -> {
                    if (client != null) {
                        client.setScreen(new ErydonTooltipConfigScreen(parent, !tooltipsEnabled, currentDelayMs()));
                    }
                }
        ));
        if (!tooltipsEnabled) toggleButton.setTooltip(Tooltip.of(description()));

        if (tooltipsEnabled) {
            tooltipDelaySlider = addDrawableChild(new TooltipDelaySlider(
                    contentLeft,
                    panelTop + 116,
                    contentWidth,
                    20,
                    tooltipDelayMs,
                    value -> this.tooltipDelayMs = value
            ));
            tooltipDelaySlider.setTooltip(Tooltip.of(description()));
        }

        addDrawableChild(new ErydonConfigUi.Button(contentLeft, buttonY, buttonWidth, 20, Text.translatable("button.erydon.reset"), 16, 42, button -> {
            if (client != null) {
                client.setScreen(new ErydonTooltipConfigScreen(parent, true, ErydonConfig.DEFAULT_TOOLTIP_DELAY_MS));
            }
        }).withStyle(ErydonConfigUi.Button.Style.QUIET));

        addDrawableChild(new ErydonConfigUi.Button(
                contentLeft + buttonWidth + 8,
                buttonY,
                buttonWidth,
                20,
                Text.translatable("gui.cancel"),
                146,
                172,
                button -> close()
        ));

        addDrawableChild(new ErydonConfigUi.Button(
                contentLeft + (buttonWidth + 8) * 2,
                buttonY,
                buttonWidth,
                20,
                Text.translatable("gui.done"),
                188,
                306,
                button -> saveAndClose()
        ).withStyle(ErydonConfigUi.Button.Style.PRIMARY));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        ErydonConfigUi.drawBlackBackground(context, width, height);
        drawPanel(context);
        super.render(context, mouseX, mouseY, delta);
        int left = ErydonConfigUi.panelLeft(width) + 24;
        int top = ErydonConfigUi.panelTop(height, ErydonConfigUi.FORM_PANEL_HEIGHT);
        int contentWidth = ErydonConfigUi.panelWidth(width) - 48;
        if (mouseX >= left && mouseX < left + contentWidth) {
            int descriptionTop = top + (tooltipsEnabled ? 140 : 112);
            if (mouseY >= descriptionTop && mouseY < descriptionBottom(top)
                    && ErydonConfigUi.wrap(description().getString(), contentWidth,
                    ErydonConfigUi.DESCRIPTION_TEXT_SCALE).size() > descriptionLines(top)) {
                context.drawOrderedTooltip(textRenderer, textRenderer.wrapLines(description(), contentWidth), mouseX, mouseY);
            } else if (saveFailed && mouseY >= statusTop(top)
                    && mouseY < statusTop(top) + ErydonConfigUi.STATUS_STRIP_HEIGHT) {
                context.drawOrderedTooltip(textRenderer, textRenderer.wrapLines(
                        Text.translatable("message.erydon.config.status.save_failed"), contentWidth), mouseX, mouseY);
            }
        }
    }

    @Override
    public void close() {
        if (client != null) {
            client.setScreen(parent);
        }
    }

    private void drawPanel(DrawContext context) {
        int left = ErydonConfigUi.panelLeft(width);
        int top = ErydonConfigUi.panelTop(height, ErydonConfigUi.FORM_PANEL_HEIGHT);
        int right = left + ErydonConfigUi.panelWidth(width);
        int bottom = top + ErydonConfigUi.FORM_PANEL_HEIGHT;
        int contentLeft = left + 24;

        ErydonConfigUi.drawPanelBackground(context, left, top, right, bottom);
        ErydonConfigUi.drawPageTitle(context, title, left + ErydonConfigUi.panelWidth(width) / 2, top + ErydonConfigUi.PAGE_TITLE_Y_OFFSET);

        if (saveFailed) {
            ErydonConfigUi.drawStatusStrip(
                    context,
                    Text.translatable("message.erydon.config.status.save_failed"),
                    contentLeft,
                    statusTop(top),
                    right - contentLeft - 24,
                    ErydonConfigUi.StatusTone.ERROR
            );
        }

        context.drawText(
                textRenderer,
                ErydonConfigUi.cinzel(Text.translatable("option.erydon.tooltips_enabled")),
                contentLeft,
                top + 64,
                ErydonConfigUi.TEXT_COLOR,
                false
        );
        if (tooltipsEnabled) {
            context.drawText(
                    textRenderer,
                    ErydonConfigUi.cinzel(Text.translatable("option.erydon.tooltip_delay")),
                    contentLeft,
                    top + 106,
                    ErydonConfigUi.TEXT_COLOR,
                    false
            );
            ErydonConfigUi.drawWrappedScaledText(
                    context,
                    Text.translatable("option.erydon.tooltip_delay.description"),
                    contentLeft,
                    top + 140,
                    right - contentLeft - 24,
                    descriptionLines(top),
                    ErydonConfigUi.DESCRIPTION_TEXT_SCALE,
                    ErydonConfigUi.MUTED_TEXT_COLOR
            );
        } else {
            ErydonConfigUi.drawWrappedScaledText(
                    context,
                    Text.translatable("option.erydon.tooltips_disabled.description"),
                    contentLeft,
                    top + 112,
                    right - contentLeft - 24,
                    descriptionLines(top),
                    ErydonConfigUi.DESCRIPTION_TEXT_SCALE,
                    ErydonConfigUi.MUTED_TEXT_COLOR
            );
        }
    }

    private Text description() {
        return Text.translatable(tooltipsEnabled ? "option.erydon.tooltip_delay.description"
                : "option.erydon.tooltips_disabled.description");
    }

    private static int statusTop(int panelTop) {
        return panelTop + ErydonConfigUi.FORM_PANEL_HEIGHT - 29 - ErydonConfigUi.STATUS_STRIP_HEIGHT - 4;
    }

    private int descriptionBottom(int panelTop) {
        return saveFailed ? statusTop(panelTop) - 4 : panelTop + ErydonConfigUi.FORM_PANEL_HEIGHT - 35;
    }

    private int descriptionLines(int panelTop) {
        int available = descriptionBottom(panelTop) - panelTop - (tooltipsEnabled ? 140 : 112);
        return Math.max(1, 1 + (available - textRenderer.fontHeight)
                / ErydonConfigUi.lineHeight(ErydonConfigUi.DESCRIPTION_TEXT_SCALE));
    }

    @Override public Text getNarratedTitle() {
        var narration = super.getNarratedTitle().copy().append(". ").append(description());
        if (saveFailed) narration.append(". ").append(Text.translatable("message.erydon.config.status.save_failed"));
        return narration;
    }

    private int currentDelayMs() {
        return tooltipDelaySlider == null ? tooltipDelayMs : tooltipDelaySlider.getDelayMs();
    }

    private void saveAndClose() {
        if (ErydonConfig.replaceClientSettings(new ErydonConfig.ClientSnapshot(
                tooltipsEnabled,
                currentDelayMs(),
                ErydonConfig.clientSettings().highPolish()
        ))) {
            close();
        } else {
            saveFailed = true;
        }
    }

    private static final class TooltipDelaySlider extends ErydonConfigUi.Slider {
        private int delayMs;
        private final IntConsumer changeListener;

        private TooltipDelaySlider(int x, int y, int width, int height, int delayMs, IntConsumer changeListener) {
            super(x, y, width, height, Text.empty(), normalizedValue(delayMs));
            this.delayMs = ErydonConfig.clampTooltipDelay(delayMs);
            this.changeListener = changeListener;
            updateMessage();
        }

        private int getDelayMs() {
            return delayMs;
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.translatable("option.erydon.tooltip_delay.value", delayMs));
        }

        @Override
        protected void applyValue() {
            int rawValue = (int) Math.round(value * ErydonConfig.MAX_TOOLTIP_DELAY_MS);
            delayMs = MathHelper.clamp(
                    Math.round((float) rawValue / ErydonConfig.TOOLTIP_DELAY_STEP_MS) * ErydonConfig.TOOLTIP_DELAY_STEP_MS,
                    ErydonConfig.MIN_TOOLTIP_DELAY_MS,
                    ErydonConfig.MAX_TOOLTIP_DELAY_MS
            );
            value = normalizedValue(delayMs);
            changeListener.accept(delayMs);
        }

        private static double normalizedValue(int delayMs) {
            return ErydonConfig.clampTooltipDelay(delayMs) / (double) ErydonConfig.MAX_TOOLTIP_DELAY_MS;
        }
    }
}
