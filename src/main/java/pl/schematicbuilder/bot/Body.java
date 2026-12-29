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
        input.jump = sneak && Aim.hover; // skok i kucanie naraz znoszą się, więc lecąca postać nie opada
        mc.player.setSprinting(false);
    }

    /** Utrzymuje kreatywny lot; true, gdy postać już leci. */
    public boolean keepFlying() {
        ClientPlayerEntity p = mc.player;
        if (p.getAbilities().flying && !p.isOnGround()) return true;
        if (p.isOnGround()) {
            input().stop();
            input.sneak = false;
            input.jump = true;
            return false;
        }
        p.getAbilities().flying = true;
        p.sendAbilitiesUpdate();
        return true;
    }

    /** O tyle przesuwa się w locie postać po jednym ticku trzymania klawisza, zanim sama wyhamuje. */
    private static final double TAP = 0.53;

    /**
     * Leci do komórki zwykłymi klawiszami. W locie postać długo wytraca prędkość, więc liczy się nie to, gdzie jest,
     * tylko gdzie się zatrzyma. Krótkie odległości składa z dwóch stuknięć pod kątem, bo jedno ma stałą długość.
     * True, gdy po puszczeniu klawiszy postać stanie na miejscu.
     */
    public boolean fly(int cx, int cy, int cz) {
        ClientPlayerEntity p = mc.player;
        BotInput in = input();
        in.stop();
        in.sneak = false;
        Vec3d v = p.getVelocity();
        double ex = cx + 0.5 - p.getX() - v.x * 11.1, ez = cz + 0.5 - p.getZ() - v.z * 11.1, d = Math.sqrt(ex * ex + ez * ez);
        if (d > 0.12) {
            double turn = d > 2 * TAP || Math.abs(d - TAP) < 0.09 ? 0 : Math.toDegrees(Math.acos(d / (2 * TAP)));
            float yaw = (float) (Math.toDegrees(Math.atan2(ez, ex)) - 90 + turn);
            look(yaw, 25);
            if (Math.abs(MathHelper.wrapDegrees(yaw - p.getYaw())) < 3) in.forward = 1;
        }
        in.sprint = in.forward > 0 && d > 3;
        p.setSprinting(in.sprint);
        double y = p.getY() + v.y * 2.5 - cy; // jedno stuknięcie w pionie to 0.375 kratki
        in.jump = y < 0.01;
        in.sneak = y > 0.4;
        return d <= 0.12 && !in.jump && !in.sneak;
    }

    public boolean slow() {
        Vec3d v = mc.player.getVelocity();
        return v.x * v.x + v.y * v.y + v.z * v.z < 0.0009;
    }

    public boolean still() {
        if (Aim.hover) return true; // celownik i tak jest sprawdzany tuż przed kliknięciem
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
