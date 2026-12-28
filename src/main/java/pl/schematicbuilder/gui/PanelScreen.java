package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import pl.schematicbuilder.SchematicBuilderClient;
import pl.schematicbuilder.bot.Builder;

/** Wspólny wygląd okien moda. Okna nie zatrzymują gry, więc bot pracuje pod spodem. */
public abstract class PanelScreen extends Screen {
    protected static final int INK = 0xFFE8ECEF, MUTED = 0xFF9AA6B2, ACCENT = 0xFF5FD38D, WARN = 0xFFFFB454, BAD = 0xFFFF6B6B;
    protected final Screen parent;
    protected int left, top, panelWidth, panelHeight;

    protected PanelScreen(String title, Screen parent) {
        super(Text.literal(title));
        this.parent = parent;
    }

    protected static Builder bot() { return SchematicBuilderClient.builder; }

    /** Miejsce, obrót i fragment wolno zmieniać tylko, gdy budowa nie trwa. */
    protected static boolean editable() {
        return bot().plan != null && (bot().state() == Builder.State.IDLE || bot().state() == Builder.State.FINISHED);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 12, 400);
        panelHeight = Math.min(height - 12, 232);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        build();
    }

    protected abstract void build();

    protected ButtonWidget button(String label, int x, int y, int w, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run()).dimensions(x, y, w, 18).build());
    }

    protected void backButton() {
        button("Wróć", left + panelWidth - 68, top + panelHeight - 24, 60, this::close);
    }

    protected void text(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawTextWithShadow(textRenderer, s, x, y, color);
    }

    protected String fit(String s, int w) {
        return textRenderer.getWidth(s) <= w ? s : textRenderer.trimToWidth(s, Math.max(0, w - 8)) + "…";
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(left - 1, top - 1, left + panelWidth + 1, top + panelHeight + 1, 0xFF38424D);
        ctx.fill(left, top, left + panelWidth, top + panelHeight, 0xF01B2026);
        ctx.fill(left, top, left + panelWidth, top + 18, 0xFF242B33);
        ctx.drawTextWithShadow(textRenderer, title, left + 8, top + 5, ACCENT);
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() { client.setScreen(parent); }
}
