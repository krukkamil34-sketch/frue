package pl.schematicbuilder.bot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Identifier;
import pl.schematicbuilder.BuildConfig;

import java.util.*;
import java.util.function.Predicate;

/** Ekwipunek: liczenie materiałów i przekładanie przedmiotów na pasek zwykłymi kliknięciami slotów. */
public final class Backpack {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final BuildConfig config;
    private int cooldown, nextSlot;
    /** Sloty paska wypełnione przez bota w trybie kreatywnym - tylko te wolno mu potem nadpisywać. */
    private final Map<Integer, Item> ownSlots = new HashMap<>();

    public Backpack(BuildConfig config) {
        this.config = config;
    }

    public void tick() {
        if (cooldown > 0) cooldown--;
    }

    public boolean creative() {
        return mc.player.getAbilities().creativeMode && config.creativeRefill;
    }

    private PlayerInventory inv() { return mc.player.getInventory(); }

    public int find(Predicate<ItemStack> test) {
        for (int i = 0; i < 36; i++) if (test.test(inv().getStack(i))) return i;
        return -1;
    }

    /** Zawartość plecaka, a opcjonalnie też shulkerów w plecaku. */
    public Map<Item, Integer> contents(boolean withShulkers) {
        Map<Item, Integer> out = new HashMap<>();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv().getStack(i);
            if (s.isEmpty()) continue;
            out.merge(s.getItem(), s.getCount(), Integer::sum);
            if (withShulkers) for (ItemStack in : inside(s)) out.merge(in.getItem(), in.getCount(), Integer::sum);
        }
        return out;
    }

    public static List<ItemStack> inside(ItemStack s) {
        if (!isShulker(s)) return List.of();
        ContainerComponent c = s.get(DataComponentTypes.CONTAINER);
        if (c == null) return List.of();
        List<ItemStack> out = new ArrayList<>();
        c.iterateNonEmpty().forEach(out::add);
        return out;
    }

    public static boolean isShulker(ItemStack s) {
        return Block.getBlockFromItem(s.getItem()) instanceof ShulkerBoxBlock;
    }

    public boolean has(Item item) {
        return creative() || find(s -> s.isOf(item)) >= 0;
    }

    public int freeSlots() {
        int n = 0;
        for (int i = 0; i < 36; i++) if (inv().getStack(i).isEmpty()) n++;
        return n;
    }

    /** Bierze przedmiot do ręki. */
    public Hands.Result equip(Item item) {
        if (mc.player.getMainHandStack().isOf(item)) return cooldown > 0 ? Hands.Result.BUSY : Hands.Result.OK;
        int at = find(s -> s.isOf(item));
        if (at < 0 && creative()) {
            if (cooldown > 0) return Hands.Result.BUSY;
            int slot = creativeSlot();
            ItemStack stack = new ItemStack(item, item.getMaxCount());
            inv().setStack(slot, stack);
            mc.interactionManager.clickCreativeStack(stack, 36 + slot);
            ownSlots.put(slot, item);
            inv().selectedSlot = slot;
            return Hands.Result.OK;
        }
        return at < 0 ? Hands.Result.FAIL : hold(at);
    }

    public Hands.Result hold(int slot) {
        if (cooldown > 0) return Hands.Result.BUSY;
        if (slot < 9) {
            if (inv().selectedSlot == slot) return Hands.Result.OK;
            inv().selectedSlot = slot;
            if (creative()) return Hands.Result.OK;
            cooldown = 1;
            return Hands.Result.BUSY;
        }
        if (mc.player.currentScreenHandler != mc.player.playerScreenHandler) return Hands.Result.BUSY;
        int target = hotbarSlot();
        mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, slot, target, SlotActionType.SWAP, mc.player);
        inv().selectedSlot = target;
        cooldown = 4;
        return Hands.Result.BUSY;
    }

    /** W kreatywnym: pusty slot, potem taki, który bot sam wypełnił; przedmioty gracza dopiero w ostateczności. */
    private int creativeSlot() {
        for (int i = 0; i < 9; i++) if (inv().getStack(i).isEmpty()) return i;
        for (int k = 1; k <= 9; k++) {
            int i = (nextSlot + k) % 9;
            Item own = ownSlots.get(i);
            if (own != null && inv().getStack(i).isOf(own)) return nextSlot = i;
        }
        return hotbarSlot();
    }

    /** Pusty slot paska, a jak nie ma - kolejny, który nie trzyma narzędzia. */
    private int hotbarSlot() {
        for (int i = 0; i < 9; i++) if (inv().getStack(i).isEmpty()) return i;
        for (int i = 0; i < 9; i++) {
            nextSlot = (nextSlot + 1) % 9;
            if (!inv().getStack(nextSlot).contains(DataComponentTypes.TOOL)) return nextSlot;
        }
        return nextSlot;
    }

    /** Slot z najszybszym narzędziem na ten blok albo -1, gdy ręka wystarczy. */
    public int bestTool(BlockState state) {
        int best = -1;
        float speed = 1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv().getStack(i);
            if (s.isEmpty()) continue;
            float v = s.getMiningSpeedMultiplier(state);
            if (state.isToolRequired() && !s.isSuitableFor(state)) v = Math.min(v, 1);
            if (s.isDamageable() && s.getMaxDamage() - s.getDamage() < 5) continue; // nie łam narzędzi
            if (v > speed) {
                speed = v;
                best = i;
            }
        }
        return best;
    }

    /** Blok na rusztowanie: najpierw wybrany w ustawieniach, potem inne tanie. */
    public Item scaffold() {
        if (!config.scaffolding) return null;
        Identifier id = Identifier.tryParse(config.scaffoldBlock);
        Item chosen = id == null ? Items.DIRT : Registries.ITEM.get(id);
        if (chosen instanceof BlockItem && has(chosen)) return chosen;
        for (Item i : List.of(Items.DIRT, Items.COBBLESTONE, Items.NETHERRACK, Items.COBBLED_DEEPSLATE, Items.STONE)) {
            if (has(i)) return i;
        }
        return null;
    }
}
