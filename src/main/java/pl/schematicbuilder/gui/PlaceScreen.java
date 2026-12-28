package pl.schematicbuilder.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import pl.schematicbuilder.core.Transform;

/** Ustawianie miejsca budowy. Zarys widać w świecie za oknem. */
public final class PlaceScreen extends PanelScreen {
    public PlaceScreen(Screen parent) { super("Miejsce budowy", parent); }

    @Override
    protected void build() {
        int x = left + 8;
        button("Tu, gdzie stoję", x, top + 40, 130, () -> move(client.player.getBlockPos()));
        button("Tam, gdzie patrzę", x + 134, top + 40, 130, this::looked);
        String[] axis = {"X", "Y", "Z"};
        for (int i = 0; i < 3; i++) {
            Direction.Axis a = Direction.Axis.values()[i];
            button(axis[i] + " −", x + i * 88, top + 74, 42, () -> shift(a, -1));
            button(axis[i] + " +", x + i * 88 + 44, top + 74, 42, () -> shift(a, 1));
        }
        button("Obróć o 90°", x, top + 116, 86, () -> MainScreen.transform(1, false));
        button("Odbij X", x + 88, top + 116, 86, () -> MainScreen.transform(0, true));
        button("Odbij Z", x + 176, top + 116, 86, () -> {
            if (!editable()) return;
            Transform t = bot().plan.transform();
            bot().plan.setTransform(new Transform(t.quarterTurns(), t.flipX(), !t.flipZ()));
            bot().resetProgress();
        });
        backButton();
    }

    private void move(BlockPos p) {
        if (!editable()) return;
        bot().plan.setOrigin(p);
        bot().resetProgress();
    }

    private void looked() {
        HitResult hit = client.player.raycast(128, 1, false);
        if (hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK) move(b.getBlockPos().offset(b.getSide()));
    }

    private void shift(Direction.Axis axis, int d) {
        move(bot().plan.origin().offset(axis, hasShiftDown() ? 10 * d : d));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        var p = bot().plan;
        text(ctx, "Narożnik: " + p.origin().toShortString() + "   Wymiary: " + p.width() + "×" + p.height() + "×" + p.length(), left + 8, top + 26, INK);
        text(ctx, "Przesuń (z Shiftem o 10):", left + 8, top + 64, MUTED);
        text(ctx, fit("Zielony zarys w świecie pokazuje, gdzie stanie budowla.", panelWidth - 16), left + 8, top + 146, MUTED);
        text(ctx, fit("Najniższa warstwa schematu stanie na wysokości Y narożnika.", panelWidth - 16), left + 8, top + 158, MUTED);
    }
}
