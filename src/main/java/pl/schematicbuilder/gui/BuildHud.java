package pl.schematicbuilder.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import pl.schematicbuilder.SchematicBuilderClient;
import pl.schematicbuilder.bot.Builder;

import java.util.ArrayList;
import java.util.List;

/** Statystyki w rogu ekranu podczas budowy. */
public final class BuildHud {
    private BuildHud() {}

    public static String time(long s) {
        if (s < 0) return "liczę...";
        return s >= 3600 ? s / 3600 + " h " + s % 3600 / 60 + " min" : s >= 60 ? s / 60 + " min " + s % 60 + " s" : s + " s";
    }

    public static void render(DrawContext ctx, MinecraftClient mc) {
        Builder b = SchematicBuilderClient.builder;
        if (b.plan == null || b.state() == Builder.State.IDLE || b.state() == Builder.State.FINISHED
                || mc.options.hudHidden || mc.currentScreen instanceof PanelScreen) return;
        TextRenderer font = mc.textRenderer;
        List<String> lines = new ArrayList<>();
        int done = b.doneCount(), total = b.total();
        lines.add(b.plan.raw.name);
        lines.add("Postawione: " + done + " / " + total);
        lines.add("Pozostało: " + (total - done));
        lines.add("Etap: " + b.phase().label + (b.phase() == Builder.Phase.BUILD || b.phase() == Builder.Phase.CLEAR
                ? ", warstwa " + (b.layer() + 1) + "/" + b.plan.height() : ""));
        lines.add("Do końca: " + time(b.eta()));
        int color = 0xFF9AA6B2;
        if (!b.message().isEmpty()) lines.add(b.message());
        int missingFrom = lines.size();
        for (Item i : b.missing()) {
            lines.add("Brak: " + i.getName().getString());
            if (lines.size() - missingFrom >= 4) break;
        }
        ItemStack item = b.currentItem();
        String now = item.isEmpty() ? "" : item.getName().getString();
        int w = 130;
        for (String s : lines) w = Math.max(w, font.getWidth(s) + 12);
        w = Math.max(w, font.getWidth(now) + 32);
        int h = lines.size() * 10 + 14 + 20;
        ctx.fill(4, 4, 4 + w, 4 + h, 0xB0101418);
        int y = 9;
        for (int i = 0; i < lines.size(); i++, y += 10) {
            ctx.drawTextWithShadow(font, lines.get(i), 10, y, i == 0 ? 0xFFE8ECEF : i >= missingFrom ? 0xFFFF6B6B : color);
            if (i == 0) {
                y += 11;
                ctx.fill(10, y, 4 + w - 6, y + 4, 0xFF2D3640);
                ctx.fill(10, y, 10 + (int) ((w - 12) * b.percent() / 100), y + 4, 0xFF5FD38D);
                String pct = String.format("%.1f%%", b.percent());
                ctx.drawTextWithShadow(font, pct, 4 + w - 6 - font.getWidth(pct), 9, 0xFF5FD38D);
                y -= 4;
            }
        }
        if (!item.isEmpty()) {
            ctx.drawItem(item, 8, y);
            ctx.drawTextWithShadow(font, now, 28, y + 4, 0xFFE8ECEF);
        }
    }
}
