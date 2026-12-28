package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

public final class PreviewScreen extends PanelScreen {
    private int view, layers = Integer.MAX_VALUE;

    public PreviewScreen(Screen parent) { super("Podgląd konstrukcji", parent); }

    @Override
    protected void build() {
        int x = left + 8, w = 96;
        button("Obejrzyj z boku", x, top + 26, w, () -> view++);
        button("Warstwa wyżej", x, top + 50, w, () -> layer(1));
        button("Warstwa niżej", x, top + 70, w, () -> layer(-1));
        button("Całość", x, top + 90, w, () -> layers = Integer.MAX_VALUE);
        backButton();
    }

    private void layer(int d) {
        int h = bot().plan.height();
        layers = Math.max(1, Math.min(h, Math.min(layers, h) + (hasShiftDown() ? 10 * d : d)));
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        layer((int) Math.signum(v));
        return true;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int h = bot().plan.height(), size = Math.min(panelHeight - 50, panelWidth - 124);
        Preview.draw(ctx, left + 114, top + 24, size, view, layers);
        text(ctx, "Warstwy: " + Math.min(layers, h) + " / " + h, left + 8, top + 116, MUTED);
    }
}
