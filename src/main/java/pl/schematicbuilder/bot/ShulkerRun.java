package pl.schematicbuilder.bot;

import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import pl.schematicbuilder.core.Grid;

import java.util.*;
import java.util.function.Predicate;

/** Stawia shulkera z plecaka, wyjmuje potrzebne materiały, niszczy go i podnosi z powrotem. */
public final class ShulkerRun {
    private enum Stage { PLACE, OPEN, TAKE, CLOSE, BREAK, PICKUP }

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Body body;
    private final Hands hands;
    private final Backpack backpack;
    private final Set<Item> missing;
    private final Item shulker;
    private final BlockPos spot;
    private final Map<Item, Integer> need;
    private final int shulkersBefore;
    private Stage stage = Stage.PLACE;
    private int ticks, retryAt;
    public String problem;

    private ShulkerRun(Body body, Hands hands, Backpack backpack, Item shulker, BlockPos spot, Set<Item> missing,
                       Map<Item, Integer> need, int before) {
        this.body = body;
        this.hands = hands;
        this.backpack = backpack;
        this.missing = missing;
        this.shulker = shulker;
        this.spot = spot;
        this.need = new HashMap<>(need);
        this.shulkersBefore = before;
    }

    /** Null, gdy żaden shulker nie ma potrzebnych rzeczy albo nie ma gdzie go postawić. */
    public static ShulkerRun start(Body body, Hands hands, Backpack backpack, Set<Item> missing, Map<Item, Integer> need,
                                   WorldGrid grid, Predicate<BlockPos> reserved) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int slot = backpack.find(s -> Backpack.inside(s).stream().anyMatch(i -> missing.contains(i.getItem())));
        if (slot < 0 || backpack.freeSlots() < 1) return null;
        ItemStack stack = mc.player.getInventory().getStack(slot);
        BlockPos feet = mc.player.getBlockPos();
        for (BlockPos p : BlockPos.iterateOutwards(feet, 3, 1, 3)) {
            if (p.getX() == feet.getX() && p.getZ() == feet.getZ() || reserved.test(p) || reserved.test(p.up())) continue;
            if (grid.cell(p.getX(), p.getY(), p.getZ()) != Grid.OPEN || grid.cell(p.getX(), p.getY() + 1, p.getZ()) != Grid.OPEN) continue;
            if (grid.cell(p.getX(), p.getY() - 1, p.getZ()) != Grid.FULL || !mc.world.getBlockState(p).isAir()) continue;
            if (Aim.place(mc.world, p, state(stack.getItem()), stack, mc.player.getPos(), hands.reach(), false) == null) continue;
            return new ShulkerRun(body, hands, backpack, stack.getItem(), p.toImmutable(), missing, need, count(stack.getItem()));
        }
        return null;
    }

    private boolean useful(ItemStack s) {
        return Backpack.inside(s).stream().anyMatch(i -> missing.contains(i.getItem()));
    }

    private static net.minecraft.block.BlockState state(Item item) {
        return Block.getBlockFromItem(item).getDefaultState(); // domyślnie otwiera się do góry
    }

    private static int count(Item item) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        int n = 0;
        for (int i = 0; i < 36; i++) if (p.getInventory().getStack(i).isOf(item)) n += p.getInventory().getStack(i).getCount();
        return n;
    }

    private Hands.Result fail(String why) {
        problem = why;
        if (mc.player.currentScreenHandler instanceof ShulkerBoxScreenHandler) mc.player.closeHandledScreen();
        return Hands.Result.FAIL;
    }

    private void next(Stage s) {
        stage = s;
        ticks = 0;
    }

    public BlockPos spot() { return spot; }

    public Hands.Result tick() {
        ticks++;
        String where = " (x=" + spot.getX() + " y=" + spot.getY() + " z=" + spot.getZ() + ")";
        switch (stage) {
            case PLACE -> {
                // Przy kilku shulkerach w tym samym kolorze liczy się zawartość, nie rodzaj przedmiotu.
                if (!useful(mc.player.getMainHandStack())) {
                    int s = backpack.find(this::useful);
                    if (s < 0) return fail("Zniknął shulker z materiałami");
                    if (backpack.hold(s) == Hands.Result.FAIL || ticks > 60) return fail("Nie udało się wziąć shulkera do ręki");
                    body.stop(false);
                    return Hands.Result.BUSY;
                }
                Hands.Result r = hands.place(spot, state(shulker), shulker, false);
                if (r == Hands.Result.FAIL) return fail("Nie udało się postawić shulkera");
                if (r == Hands.Result.OK) next(Stage.OPEN);
            }
            case OPEN -> {
                if (mc.player.currentScreenHandler instanceof ShulkerBoxScreenHandler) next(Stage.TAKE);
                else if (ticks > 120) return fail("Shulker się nie otwiera - został na ziemi" + where);
                else if (ticks >= retryAt) {
                    if (hands.use(spot) == Hands.Result.OK) retryAt = ticks + 30; // serwer potrzebuje chwili na odpowiedź
                } else body.stop(false);
            }
            case TAKE -> {
                body.stop(false);
                if (!(mc.player.currentScreenHandler instanceof ShulkerBoxScreenHandler h)) {
                    next(Stage.BREAK);
                    break;
                }
                if (ticks < 8 || ticks % 4 != 0) break; // zawartość przychodzi z serwera chwilę po otwarciu
                // Jeden slot musi zostać wolny na samego shulkera.
                for (int i = 0; i < 27 && backpack.freeSlots() > 1; i++) {
                    ItemStack s = h.getSlot(i).getStack();
                    int want = need.getOrDefault(s.getItem(), 0);
                    if (s.isEmpty() || want <= 0) continue;
                    need.put(s.getItem(), want - s.getCount());
                    mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
                    return Hands.Result.BUSY;
                }
                next(Stage.CLOSE);
            }
            case CLOSE -> {
                if (ticks == 1) mc.player.closeHandledScreen();
                if (ticks > 15) next(Stage.BREAK); // pokrywa musi się domknąć
            }
            case BREAK -> {
                Hands.Result r = hands.breakBlock(spot);
                if (r == Hands.Result.FAIL) return fail("Nie udało się podnieść shulkera" + where);
                if (r == Hands.Result.OK) next(Stage.PICKUP);
            }
            case PICKUP -> {
                if (count(shulker) >= shulkersBefore) {
                    body.stop(false);
                    return Hands.Result.OK;
                }
                if (ticks > 160) return fail("Shulker leży na ziemi - podnieś go" + where);
                Vec3d c = Vec3d.ofBottomCenter(spot);
                body.walk(c.x, c.z, true, false);
            }
        }
        return Hands.Result.BUSY;
    }

}
