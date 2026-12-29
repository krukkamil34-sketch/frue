package pl.schematicbuilder.bot;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import pl.schematicbuilder.BuildConfig;

/** Ręce postaci: najpierw obraca głowę, sprawdza celownik i dopiero wtedy klika. */
public final class Hands {
    public enum Result { BUSY, OK, FAIL }

    /** Mixin czyta tę flagę, żeby gra nie przerywała kopania prowadzonego przez bota. */
    public static boolean breaking;

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Body body;
    private final Backpack backpack;
    private final BuildConfig config;
    private int cooldown, waited;
    private BlockPos job;

    public Hands(Body body, Backpack backpack, BuildConfig config) {
        this.body = body;
        this.backpack = backpack;
        this.config = config;
    }

    public void tick() {
        if (cooldown > 0) cooldown--;
    }

    public void reset() {
        job = null;
        waited = 0;
        if (breaking) {
            breaking = false;
            if (mc.interactionManager != null && mc.player != null) mc.interactionManager.cancelBlockBreaking();
        }
    }

    private Result finish(Result r) {
        reset();
        return r;
    }

    private void begin(BlockPos target) {
        if (!target.equals(job)) {
            reset();
            job = target.toImmutable();
        }
        waited++;
    }

    public double reach() {
        // Zasięg podaje gra (w kreatywnym jest większy); zapas zostaje na ruch między celowaniem a kliknięciem.
        double range = mc.player.getBlockInteractionRange();
        return Aim.hover ? Math.min(5, range) - 0.35 : Math.min(4.5, range) - 0.1;
    }

    /** Ile ticków czekać na odsłonięcie bloku: w locie tylko dopóki postać jeszcze sunie. */
    private int patience() {
        if (!Aim.hover) return 6;
        return body.slow() ? 1 : 25;
    }

    /** Czy oczy są już na wysokości, dla której liczono celowanie. */
    private boolean posture(boolean sneak) {
        if (Aim.hover) return mc.player.isSneaking() == sneak;
        double eye = mc.player.getEyeY() - mc.player.getY();
        return Math.abs(eye - Aim.eye(sneak)) < 0.02;
    }

    private BlockHitResult crosshair() {
        ClientPlayerEntity p = mc.player;
        return Aim.ray(mc.world, p.getEyePos(), p.getYaw(), p.getPitch(), Math.min(5, p.getBlockInteractionRange()));
    }

    /** Czy celownik już teraz wskazuje miejsce, z którego powstanie właściwy blok. */
    public boolean canClick(BlockPos target, BlockState wanted, Item item, boolean onSelf) {
        ClientPlayerEntity p = mc.player;
        BlockHitResult hit = crosshair();
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        if (!p.isSneaking() && Aim.interactive(mc.world.getBlockState(hit.getBlockPos()))) return false;
        BlockState made = Aim.predict(mc.world, target, wanted, new ItemStack(item), hit, p.getYaw(), p.getPitch(), p.isSneaking());
        return made != null && Aim.improves(mc.world.getBlockState(target), made, wanted, onSelf);
    }

    public Result place(BlockPos target, BlockState wanted, Item item, boolean onSelf) {
        begin(target);
        if (waited > 80 || !(item instanceof BlockItem)) return finish(Result.FAIL);
        ClientPlayerEntity p = mc.player;
        Result held = backpack.equip(item);
        if (held == Result.FAIL) return finish(held);
        ItemStack stack = held == Result.OK ? p.getMainHandStack() : new ItemStack(item);
        if (Aim.hover && held == Result.OK && cooldown == 0) {
            // W locie nie czekamy na wyhamowanie: jeśli celownik już teraz wskazuje dobre miejsce, klikamy.
            BlockState now = mc.world.getBlockState(target);
            if (canClick(target, wanted, item, onSelf)) {
                click(crosshair());
                if (mc.world.getBlockState(target) != now) return finish(Result.OK);
            }
        }
        Aim.Click click = Aim.place(mc.world, target, wanted, stack, p.getPos(), reach(), onSelf);
        if (click == null) {
            body.stop(!Aim.hover);
            return waited > patience() ? finish(Result.FAIL) : Result.BUSY;
        }
        body.stop(click.sneak());
        boolean aimed = body.look(click.yaw(), click.pitch());
        if (held != Result.OK || !aimed || cooldown > 0 || !body.still() || !posture(click.sneak())) return Result.BUSY;
        BlockHitResult hit = crosshair();
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(click.block()) || hit.getSide() != click.side()) return Result.BUSY;
        BlockState now = mc.world.getBlockState(target);
        BlockState made = Aim.predict(mc.world, target, wanted, stack, hit, p.getYaw(), p.getPitch(), click.sneak());
        if (made == null || !Aim.improves(now, made, wanted, onSelf)) return Result.BUSY;
        click(hit);
        boolean ok = mc.world.getBlockState(target) != now;
        return finish(ok ? Result.OK : Result.FAIL);
    }

    /** Kliknięcie prawym: przełącznik, otwieranie drzwi, shulker. */
    public Result use(BlockPos target) {
        begin(target);
        if (waited > 60) return finish(Result.FAIL);
        ClientPlayerEntity p = mc.player;
        Aim.Click click = Aim.touch(mc.world, target, p.getPos(), reach(), false);
        body.stop(false);
        if (click == null) return waited > 6 ? finish(Result.FAIL) : Result.BUSY;
        if (!body.look(click.yaw(), click.pitch()) || cooldown > 0 || !posture(false)) return Result.BUSY;
        BlockHitResult hit = crosshair();
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target)) return Result.BUSY;
        click(hit);
        return finish(Result.OK);
    }

    private int delay() {
        return mc.player.getAbilities().creativeMode ? 1 : config.clickDelay;
    }

    private void click(BlockHitResult hit) {
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        mc.player.swingHand(Hand.MAIN_HAND);
        cooldown = delay();
    }

    /** Słupek: w najwyższym punkcie skoku stawia blok pod stopami. */
    public Result placeBelow(BlockPos target, Item item) {
        begin(target);
        if (waited > 60) return finish(Result.FAIL);
        ClientPlayerEntity p = mc.player;
        Result held = backpack.equip(item);
        if (held == Result.FAIL) return finish(held);
        BotInput in = body.input();
        in.stop();
        in.sneak = false;
        Vec3d center = Vec3d.ofBottomCenter(target);
        double off = Math.hypot(p.getX() - center.x, p.getZ() - center.z);
        if (p.isOnGround() && off > 0.2) {
            body.walk(center.x, center.z, true, false);
            return Result.BUSY;
        }
        boolean aimed = body.look(p.getYaw(), 90);
        if (!aimed || held != Result.OK || cooldown > 0) return Result.BUSY;
        if (p.isOnGround()) {
            in.jump = true;
            return Result.BUSY;
        }
        if (p.getY() < target.getY() + 1.0) return Result.BUSY;
        BlockHitResult hit = crosshair();
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().offset(hit.getSide()).equals(target)) return Result.BUSY;
        click(hit);
        return finish(mc.world.getBlockState(target).isReplaceable() ? Result.FAIL : Result.OK);
    }

    public Result breakBlock(BlockPos target) {
        begin(target);
        BlockState state = mc.world.getBlockState(target);
        if (state.isAir() || !state.getFluidState().isEmpty() && state.isReplaceable()) return finish(Result.OK);
        if (waited > 600 || state.getHardness(mc.world, target) < 0) return finish(Result.FAIL);
        ClientPlayerEntity p = mc.player;
        boolean sneak = !Aim.hover && !BlockPos.ofFloored(p.getX(), p.getY() - 0.3, p.getZ()).equals(target);
        body.stop(sneak);
        Aim.Click click = Aim.touch(mc.world, target, p.getPos(), reach(), sneak);
        if (click == null) return waited > patience() && !breaking ? finish(Result.FAIL) : Result.BUSY;
        int tool = p.getAbilities().creativeMode ? -1 : backpack.bestTool(state);
        if (tool >= 0 && backpack.hold(tool) != Result.OK) return Result.BUSY;
        BlockHitResult hit = crosshair();
        boolean onTarget = hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(target);
        boolean aimed = body.look(click.yaw(), click.pitch());
        if (!aimed && !(Aim.hover && onTarget) || !posture(sneak) || cooldown > 0 && !breaking) return Result.BUSY;
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(target)) return Result.BUSY;
        if (p.getAbilities().creativeMode) {
            // W kreatywnym blok znika od jednego kliknięcia; mieczem nie da się tam kopać.
            if (p.getMainHandStack().contains(DataComponentTypes.TOOL)) {
                Item block = backpack.scaffold();
                backpack.equip(block == null ? Items.DIRT : block);
            }
            mc.interactionManager.attackBlock(target, hit.getSide());
            p.swingHand(Hand.MAIN_HAND);
            cooldown = delay();
            return mc.world.getBlockState(target).isAir() ? finish(Result.OK) : Result.BUSY;
        }
        breaking = true;
        if (mc.interactionManager.updateBlockBreakingProgress(target, hit.getSide())) p.swingHand(Hand.MAIN_HAND);
        if (mc.world.getBlockState(target).isAir()) {
            cooldown = delay();
            return finish(Result.OK);
        }
        return Result.BUSY;
    }
}
