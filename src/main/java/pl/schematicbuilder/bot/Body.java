package pl.schematicbuilder.bot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Nogi i głowa postaci: chodzenie i płynne obracanie wzroku. */
public final class Body {
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Runnable takeover;
    private BotInput input;
    public float turnSpeed = 25;

    public Body(Runnable takeover) {
        this.takeover = takeover;
    }

    public ClientPlayerEntity player() { return mc.player; }

    public BotInput input() {
        if (input == null || mc.player.input != input) { // po odrodzeniu gra tworzy nowe wejście
            input = new BotInput(mc.options, takeover);
            mc.player.input = input;
        }
        return input;
    }

    public void release() {
        if (mc.player != null && input != null && mc.player.input == input) {
            mc.player.input = new KeyboardInput(mc.options);
            mc.player.setSprinting(false);
        }
        input = null;
    }

    public void stop(boolean sneak) {
        input().stop();
        input.sneak = sneak;
        mc.player.setSprinting(false);
    }

    public boolean still() {
        Vec3d v = mc.player.getVelocity();
        return mc.player.isOnGround() && v.x * v.x + v.z * v.z < 0.0009;
    }

    /** Obraca wzrok o najwyżej turnSpeed. True, gdy głowa już wcześniej patrzyła dokładnie tam. */
    public boolean look(float yaw, float pitch) {
        ClientPlayerEntity p = mc.player;
        float dy = MathHelper.wrapDegrees(yaw - p.getYaw()), dp = pitch - p.getPitch();
        boolean aimed = Math.abs(dy) < 0.02f && Math.abs(dp) < 0.02f;
        p.setYaw(p.getYaw() + MathHelper.clamp(dy, -turnSpeed, turnSpeed));
        p.setPitch(p.getPitch() + MathHelper.clamp(dp, -turnSpeed, turnSpeed));
        return aimed;
    }

    /** Idzie w stronę punktu. Blisko celu nie kręci głową, tylko koryguje krokami w bok. */
    public void walk(double x, double z, boolean sneak, boolean sprint) {
        ClientPlayerEntity p = mc.player;
        BotInput in = input();
        double dx = x - p.getX(), dz = z - p.getZ(), dist = Math.sqrt(dx * dx + dz * dz);
        in.stop();
        in.sneak = sneak;
        if (dist < 0.05) return;
        float target = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        if (dist > 0.7) look(target, MathHelper.clamp(p.getPitch(), 5, 35));
        double a = Math.toRadians(MathHelper.wrapDegrees(target - p.getYaw()));
        in.forward = Math.cos(a) > 0.38 ? 1 : Math.cos(a) < -0.38 ? -1 : 0;
        in.side = Math.sin(a) > 0.38 ? -1 : Math.sin(a) < -0.38 ? 1 : 0;
        in.sprint = sprint && !sneak && in.forward > 0 && dist > 0.7;
        p.setSprinting(in.sprint);
    }
}
