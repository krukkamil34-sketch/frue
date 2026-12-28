package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;

import java.util.List;

/** Przewijana lista wierszy. */
public abstract class ListScreen extends PanelScreen {
    protected record Row(ItemStack icon, String text, String right, int color, Runnable click) {}

    private static final int ROW = 18;
    protected List<Row> rows = List.of();
    private int scroll;

    protected ListScreen(String title, Screen parent) { super(title, parent); }

    protected abstract List<Row> load();

    protected String empty() { return "Pusto"; }

    protected int listTop() { return top + 22; }
    private int listBottom() { return top + panelHeight - 28; }

    @Override
    protected void build() {
        backButton();
        rows = load();
        scroll = clamp(scroll);
    }

    private int clamp(int v) {
        return Math.max(0, Math.min(v, Math.max(0, rows.size() - (listBottom() - listTop()) / ROW)));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        if (rows.isEmpty()) text(ctx, empty(), left + 8, listTop() + 4, MUTED);
        int right = left + panelWidth - 10;
        for (int i = scroll, y = listTop(); i < rows.size() && y + ROW <= listBottom(); i++, y += ROW) {
            Row r = rows.get(i);
            if (r.click != null && i == rowAt(mouseX, mouseY)) ctx.fill(left + 4, y, right + 2, y + ROW, 0x30FFFFFF);
            int x = left + 8;
            if (!r.icon.isEmpty()) {
                ctx.drawItem(r.icon, x, y + 1);
                x += 20;
            }
            int rw = textRenderer.getWidth(r.right);
            text(ctx, r.right, right - rw - 4, y + 5, r.color);
            text(ctx, fit(r.text, right - rw - 12 - x), x, y + 5, r.color);
        }
        int visible = (listBottom() - listTop()) / ROW;
        if (rows.size() > visible) {
            int h = visible * ROW, bar = Math.max(12, h * visible / rows.size());
            int y = listTop() + (h - bar) * scroll / (rows.size() - visible);
            ctx.fill(right + 3, y, right + 6, y + bar, 0xFF5A6672);
        }
    }

    private int rowAt(double mx, double my) {
        if (mx < left + 4 || mx > left + panelWidth - 8 || my < listTop() || my >= listBottom()) return -1;
        int i = scroll + (int) (my - listTop()) / ROW;
        return i < rows.size() ? i : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int i = rowAt(mx, my);
        if (button == 0 && i >= 0 && rows.get(i).click != null) {
            rows.get(i).click.run();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        scroll = clamp(scroll - (int) Math.signum(v) * 3);
        return true;
    }
}
