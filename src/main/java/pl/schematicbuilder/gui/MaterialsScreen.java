package pl.schematicbuilder.gui;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/** Czego i ile jeszcze trzeba, razem z tym, co jest w plecaku i shulkerach. */
public final class MaterialsScreen extends ListScreen {
    public MaterialsScreen(Screen parent) { super("Materiały: masz / potrzeba", parent); }

    @Override
    protected List<Row> load() {
        Map<Item, Integer> need = bot().plan.materials(bot().done());
        Map<Item, Integer> have = client.player == null ? Map.of() : bot().backpack().contents(true);
        boolean creative = client.player != null && bot().backpack().creative();
        List<Map.Entry<Item, Integer>> list = new ArrayList<>(need.entrySet());
        // Braki na górze, potem od największej liczby.
        list.sort(Comparator.<Map.Entry<Item, Integer>, Boolean>comparing(e -> have.getOrDefault(e.getKey(), 0) >= e.getValue())
                .thenComparing(e -> -e.getValue()));
        List<Row> out = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : list) {
            int n = have.getOrDefault(e.getKey(), 0), want = e.getValue();
            boolean ok = creative || n >= want;
            String right = creative ? want + "  (kreatywny - biorę sam)" : n + " / " + want + (ok ? "" : "  brak " + stacks(want - n, e.getKey().getMaxCount()));
            out.add(new Row(new ItemStack(e.getKey()), e.getKey().getName().getString(), right, ok ? ACCENT : BAD, null));
        }
        return out;
    }

    private static String stacks(int n, int max) {
        return n < max || max == 1 ? String.valueOf(n) : n + " (" + n / max + "×" + max + (n % max > 0 ? "+" + n % max : "") + ")";
    }

    @Override
    protected String empty() { return "Wszystko już stoi"; }
}
