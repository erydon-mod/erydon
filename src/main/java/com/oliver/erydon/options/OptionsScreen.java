package com.oliver.erydon.options;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;

import static com.oliver.erydon.options.FamilyUi.*;

/** Keep the real model visible while editing a draft. Escape discards changes. */
final class OptionsScreen extends Screen {
    private static final int PAD = 15, ROW = 26, BUTTON = 21;
    private final Draft draft;
    private final String owner;
    private final Preview scene = new Preview();
    private int x, y, w, h, split, first, rows, margin, rowY;
    private float yaw = -32;
    private boolean stale;

    OptionsScreen(Draft draft) {
        super(text(draft.state().getBlock().getName()));
        this.draft = draft;
        owner = Registries.BLOCK.getId(draft.state().getBlock()).getNamespace();
        var facing = net.minecraft.state.property.Properties.HORIZONTAL_FACING;
        if (draft.state().contains(facing)) yaw += draft.state().get(facing).asRotation();
    }

    private void button(String label, int x, int y, int w, Runnable click) {
        addDrawableChild(new FamilyUi.Button(x, y, w, BUTTON, text(label), "Apply".equals(label), b -> click.run()));
    }

    @Override protected void init() {
        w = Math.min(428, width - 12);
        h = Math.min(height - 12, Math.max(204, 100 + draft.controls().size() * ROW));
        x = (width - w) / 2;
        y = (height - h) / 2;
        split = x + Math.round(w * (w < 370 ? 0.38f : 0.415f));
        rebuild();
    }

    private void rebuild() {
        clearChildren();
        var controls = draft.controls();
        int bodyHeight = h - 96;
        rows = Math.max(1, (bodyHeight + ROW - BUTTON) / ROW);
        first = Math.max(0, Math.min(first, controls.size() - rows));
        int visible = Math.min(rows, controls.size());
        int end = x + w - PAD;
        int group = Math.min(116, (end - split) * 51 / 100);
        margin = end - group;
        rowY = y + 50 + Math.max(0, (bodyHeight - (visible - 1) * ROW - BUTTON) / 2);
        for (int i = first; i < Math.min(first + rows, controls.size()); i++) {
            var property = controls.get(i);
            int top = rowY + (i - first) * ROW;
            button("<", margin, top, BUTTON, () -> { draft.cycle(property, -1); rebuild(); });
            button(draft.value(property), margin + BUTTON + 2, top, group - BUTTON - 2,
                    () -> { draft.cycle(property, hasShiftDown() ? -1 : 1); rebuild(); });
        }
        if (controls.size() > rows) {
            button("^", end - 44, y + 17, BUTTON, () -> { first--; rebuild(); });
            button("v", end - 21, y + 17, BUTTON, () -> { first++; rebuild(); });
        }
        int bottom = y + h - 35;
        button("Reset", x + PAD, bottom, 63, () -> { draft.reset(); rebuild(); });
        button("Cancel", end - 139, bottom, 66, this::close);
        button("Apply", end - 68, bottom, 68, () -> {
            if (draft.apply()) close();
            else stale = true;
        });
    }

    @Override public boolean mouseScrolled(double mx, double my, double amount) {
        first -= (int)Math.signum(amount);
        rebuild();
        return true;
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (mx >= x + PAD && mx < split - 10 && my >= y + 50 && my < y + h - 46 && button == 0) {
            yaw += (float)dx * 1.5f;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override public boolean shouldPause() { return false; }

    // Keep long translated headings legible at large GUI scales without switching fonts.
    private void label(DrawContext dc, String value, int left, int centerY, int room, float size, int color) {
        float scale = Math.max(.8f, Math.min(size, room / (float)Math.max(1, FamilyUi.width(value))));
        Text shown = fit(value, (int)(room / scale));
        dc.getMatrices().push();
        dc.getMatrices().translate(left, centerY, 0);
        dc.getMatrices().scale(scale, scale, 1);
        dc.drawText(textRenderer, shown, 0, -1, color, false);
        dc.getMatrices().pop();
    }

    @Override public void render(DrawContext dc, int mx, int my, float delta) {
        renderBackground(dc);
        panel(dc, x, y, w, h);
        var controls = draft.controls();
        int markH = w < 370 ? 24 : 30;
        int divider = x + PAD + Math.round(2.6f * markH) + 9;
        mark(dc, owner, x + PAD + Math.round(1.3f * markH), y + 27 - markH / 2, markH);
        dc.fill(divider, y+15, divider+1, y+39, 0xff997945);
        dc.fill(x+PAD, y+44, x+w-PAD, y+45, 0x9965492c);
        String heading = stale ? "Block changed. Reopen options." : title.getString();
        int room = x + w - PAD - divider - 11 - (controls.size() > rows ? 48 : 0);
        label(dc, heading, divider+11, y+27, room, 1.2f, stale ? 0xff82251c : INK);
        int px = x + PAD, py = y + 50, pw = split - px - 12, ph = h - 96;
        FamilyUi.preview(dc, px, py, pw, ph);
        scene.draw(dc, draft, px+3, py+3, pw-6, ph-6, yaw);
        for (int i = first; i < Math.min(first + rows, controls.size()); i++) {
            String key = Draft.title(controls.get(i).getName());
            int top = rowY + (i - first) * ROW;
            label(dc, key, split, top+BUTTON/2, margin-split-4, 1.0f, INK);
        }
        super.render(dc, mx, my, delta);
        if (mx >= divider && mx < divider+11+room && my >= y+10 && my < y+42 && FamilyUi.width(heading) > room)
            FamilyUi.tooltip(dc, text(heading), mx, my);
        for (int i = first; i < Math.min(first + rows, controls.size()); i++) {
            int top = rowY + (i - first) * ROW;
            var p = controls.get(i);
            if (mx >= split && mx < x+w-PAD && my >= top && my < top+BUTTON)
                FamilyUi.tooltip(dc, text(Draft.title(p.getName()) + " · " + draft.value(p)), mx, my);
        }
    }

    @Override public void removed() {
        scene.close();
        super.removed();
    }
}
