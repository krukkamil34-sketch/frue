package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import pl.schematicbuilder.plan.PlacedSchematic;

/** Budowanie tylko wybranego fragmentu. */
public final class RegionScreen extends PanelScreen {
    private final TextFieldWidget[] fields = new TextFieldWidget[6];

    public RegionScreen(Screen parent) { super("Buduj tylko fragment", parent); }

    @Override
    protected void build() {
        PlacedSchematic p = bot().plan;
        int[] v = {p.minX, p.maxX, p.minY, p.maxY, p.minZ, p.maxZ};
        for (int i = 0; i < 6; i++) {
            fields[i] = new TextFieldWidget(textRenderer, left + 90 + (i % 2) * 70, top + 40 + i / 2 * 24, 50, 18, Text.literal(""));
            fields[i].setMaxLength(5);
            fields[i].setText(String.valueOf(v[i] + 1));
            addDrawableChild(fields[i]);
        }
        button("Zastosuj", left + 8, top + 120, 90, this::apply);
        button("Cały schemat", left + 102, top + 120, 90, () -> {
            if (!editable()) return;
            p.fullRegion();
            bot().resetProgress();
            clearAndInit();
        });
        backButton();
    }

    private void apply() {
        PlacedSchematic p = bot().plan;
        if (!editable()) return;
        int[] size = {p.width(), p.height(), p.length()}, v = new int[6];
        for (int i = 0; i < 6; i++) {
            try {
                v[i] = Math.max(0, Math.min(size[i / 2] - 1, Integer.parseInt(fields[i].getText().trim()) - 1));
            } catch (NumberFormatException e) {
                v[i] = i % 2 == 0 ? 0 : size[i / 2] - 1;
            }
        }
        p.minX = Math.min(v[0], v[1]); p.maxX = Math.max(v[0], v[1]);
        p.minY = Math.min(v[2], v[3]); p.maxY = Math.max(v[2], v[3]);
        p.minZ = Math.min(v[4], v[5]); p.maxZ = Math.max(v[4], v[5]);
        bot().resetProgress();
        clearAndInit();
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        PlacedSchematic p = bot().plan;
        String[] names = {"Szerokość X", "Wysokość Y", "Długość Z"};
        int[] size = {p.width(), p.height(), p.length()};
        text(ctx, "od", left + 90, top + 28, MUTED);
        text(ctx, "do", left + 160, top + 28, MUTED);
        for (int i = 0; i < 3; i++) {
            text(ctx, names[i], left + 8, top + 45 + i * 24, INK);
            text(ctx, "z " + size[i], left + 218, top + 45 + i * 24, MUTED);
        }
    }
}
