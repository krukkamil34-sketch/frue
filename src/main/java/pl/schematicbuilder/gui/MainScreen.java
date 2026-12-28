package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import pl.schematicbuilder.bot.Builder;
import pl.schematicbuilder.bot.ProjectStore;
import pl.schematicbuilder.core.SchematicLoader;
import pl.schematicbuilder.core.Transform;
import pl.schematicbuilder.plan.PlacedSchematic;

import java.nio.file.Path;
import java.util.List;

/** Główny panel: /schematicbuilder albo klawisz K. */
public final class MainScreen extends PanelScreen {
    private ButtonWidget preview, place, rotate, flip, region, materials, problems, last, start, pause, stop;
    private boolean hasLast;

    public MainScreen() { super("SchematicBuilder AI", null); }

    @Override
    protected void build() {
        hasLast = ProjectStore.exists();
        int gap = 2, w = Math.min(104, (panelWidth - 20) / 4), x = left + 8, x2 = x + w + gap, y = top + 24, h = 20;
        button("Wczytaj schemat", x, y, w, () -> client.setScreen(new FileScreen(this)));
        button("Wybierz plik...", x2, y, w, SchematicOpener::browse);
        preview = button("Podgląd", x, y += h, w, () -> client.setScreen(new PreviewScreen(this)));
        place = button("Miejsce budowy", x2, y, w, () -> client.setScreen(new PlaceScreen(this)));
        rotate = button("Obróć o 90°", x, y += h, w, () -> transform(1, false));
        flip = button("Odbij", x2, y, w, () -> transform(0, true));
        region = button("Fragment", x, y += h, w, () -> client.setScreen(new RegionScreen(this)));
        materials = button("Materiały", x2, y, w, () -> client.setScreen(new MaterialsScreen(this)));
        button("Ustawienia", x, y += h, w, () -> client.setScreen(new SettingsScreen(this)));
        problems = button("Problemy", x2, y, w, () -> client.setScreen(new ProblemsScreen(this)));
        last = button("Wznów poprzedni projekt", x, y + h, w * 2 + gap, SchematicOpener::resumeLast);
        int bw = (panelWidth - 16 - 2 * gap) / 3, by = top + panelHeight - 24;
        start = button("START", x, by, bw, () -> { bot().start(); if (bot().active()) close(); });
        pause = button("Wstrzymaj", x + bw + gap, by, bw, () -> bot().pause("Budowa wstrzymana"));
        stop = button("Zatrzymaj", x + 2 * (bw + gap), by, bw, () -> bot().stop());
        refresh();
    }

    static void transform(int turns, boolean flip) {
        PlacedSchematic p = bot().plan;
        if (!editable()) return;
        Transform t = p.transform();
        p.setTransform(new Transform(t.quarterTurns() + turns, t.flipX() ^ flip, t.flipZ()));
        bot().resetProgress();
    }

    private void refresh() {
        boolean plan = bot().plan != null, edit = editable();
        preview.active = materials.active = plan;
        place.active = rotate.active = flip.active = region.active = edit;
        problems.active = plan;
        problems.setMessage(Text.literal("Problemy (" + (plan ? bot().problems().size() + bot().plan.notes.size() : 0) + ")"));
        last.active = hasLast && !bot().active();
        start.active = plan && !bot().active();
        start.setMessage(Text.literal(bot().state() == Builder.State.PAUSED ? "Wznów budowę" : "START"));
        pause.active = bot().active();
        stop.active = plan && bot().state() != Builder.State.IDLE;
    }

    @Override
    public void tick() { refresh(); }

    @Override
    public void onFilesDropped(List<Path> paths) {
        paths.stream().filter(p -> SchematicLoader.isSupported(p.getFileName().toString())).findFirst().ifPresent(SchematicOpener::open);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int x = left + 16 + 2 * Math.min(104, (panelWidth - 20) / 4), w = left + panelWidth - 8 - x;
        PlacedSchematic p = bot().plan;
        int size = Math.min(84, w), y = top + 24;
        Preview.draw(ctx, x + (w - size) / 2, y, size, 0, Integer.MAX_VALUE);
        y += size + 4;
        if (p == null) {
            text(ctx, fit("Wczytaj plik albo upuść go tutaj", w), x, y, MUTED);
        } else {
            text(ctx, fit(p.raw.name, w), x, y, INK);
            text(ctx, fit("Wymiary: " + p.width() + "×" + p.height() + "×" + p.length(), w), x, y += 11, MUTED);
            text(ctx, fit("Miejsce: " + p.origin().toShortString(), w), x, y += 11, MUTED);
            if (bot().total() > 0) {
                text(ctx, fit("Bloki: " + bot().doneCount() + " / " + bot().total() + String.format(" (%.1f%%)", bot().percent()), w), x, y += 11, INK);
                text(ctx, fit("Pozostało: " + (bot().total() - bot().doneCount()) + "   Czas: " + BuildHud.time(bot().eta()), w), x, y += 11, MUTED);
            }
            if (bot().state() != Builder.State.IDLE) text(ctx, fit("Etap: " + bot().phase().label, w), x, y += 11, MUTED);
        }
        String note = SchematicOpener.status.isEmpty() ? bot().message() : SchematicOpener.status;
        text(ctx, fit(note, panelWidth - 16), left + 8, top + panelHeight - 36, bot().state() == Builder.State.WAITING ? WARN : ACCENT);
    }
}
