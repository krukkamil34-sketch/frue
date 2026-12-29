package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import pl.schematicbuilder.BuildConfig;
import pl.schematicbuilder.SchematicBuilderClient;

import java.util.function.Supplier;

public final class SettingsScreen extends PanelScreen {
    private final BuildConfig c = SchematicBuilderClient.config;
    private TextFieldWidget scaffold;

    public SettingsScreen(Screen parent) { super("Ustawienia", parent); }

    @Override
    protected void build() {
        int w = (panelWidth - 20) / 2, x = left + 8, x2 = x + w + 4, y = top + 24;
        option(x, y, w, () -> "Tryb: " + (c.precise ? "dokładny" : "szybki"), () -> c.precise = !c.precise);
        option(x2, y, w, () -> "Klik co " + c.clickDelay + " t.", () -> c.clickDelay = c.clickDelay % 10 + 1);
        option(x, y += 22, w, () -> "Poprawiaj złe bloki: " + yes(c.fixWrong), () -> c.fixWrong = !c.fixWrong);
        option(x2, y, w, () -> "Czyść teren: " + yes(c.clearArea), () -> c.clearArea = !c.clearArea);
        option(x, y += 22, w, () -> "Rusztowania: " + yes(c.scaffolding), () -> c.scaffolding = !c.scaffolding);
        option(x2, y, w, () -> "Bierz z shulkerów: " + yes(c.useShulkers), () -> c.useShulkers = !c.useShulkers);
        option(x, y += 22, w, () -> "Kreatywny ekwipunek: " + yes(c.creativeRefill), () -> c.creativeRefill = !c.creativeRefill);
        option(x2, y, w, () -> "Dystans od budowy: " + c.maxDistance, () -> c.maxDistance = c.maxDistance >= 128 ? 16 : c.maxDistance + 16);
        button("Pomijane bloki...", x, y + 22, w, () -> client.setScreen(new SkipScreen(this)));
        option(x2, y + 22, w, () -> "Lot w kreatywnym: " + yes(c.creativeFly), () -> c.creativeFly = !c.creativeFly);
        scaffold = new TextFieldWidget(textRenderer, x2, y + 58, w, 18, Text.literal(""));
        scaffold.setMaxLength(80);
        scaffold.setText(c.scaffoldBlock);
        scaffold.setChangedListener(s -> c.scaffoldBlock = s.trim());
        addDrawableChild(scaffold);
        backButton();
    }

    private static String yes(boolean b) { return b ? "tak" : "nie"; }

    private void option(int x, int y, int w, Supplier<String> label, Runnable change) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label.get()), b -> {
            change.run();
            b.setMessage(Text.literal(label.get()));
        }).dimensions(x, y, w, 18).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        text(ctx, "Blok rusztowania:", left + 8, scaffold.getY() + 5, INK);
        text(ctx, fit("Klawisze: K - panel, J - pauza/wznów. Ruch WASD oddaje Ci sterowanie.", panelWidth - 16), left + 8, scaffold.getY() + 26, MUTED);
        text(ctx, fit("20 t. = 1 sekunda. Zmiana trybu działa od następnego startu.", panelWidth - 16), left + 8, scaffold.getY() + 38, MUTED);
    }

    @Override
    public void close() {
        c.save();
        super.close();
    }
}
