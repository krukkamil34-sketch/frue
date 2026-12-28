package pl.schematicbuilder.gui;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class ProblemsScreen extends ListScreen {
    public ProblemsScreen(Screen parent) { super("Problemy i uwagi", parent); }

    @Override
    protected List<Row> load() {
        List<Row> out = new ArrayList<>();
        for (String s : bot().problems()) out.add(new Row(ItemStack.EMPTY, s, "", BAD, null));
        for (String s : bot().plan.notes) out.add(new Row(ItemStack.EMPTY, s, "", WARN, null));
        return out;
    }

    @Override
    protected String empty() { return "Brak problemów"; }
}
