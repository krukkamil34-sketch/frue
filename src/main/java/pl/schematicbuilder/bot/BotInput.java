package pl.schematicbuilder.bot;

import net.minecraft.client.input.KeyboardInput;
import net.minecraft.client.option.GameOptions;
import net.minecraft.util.PlayerInput;

/** Zastępuje klawiaturę: postać idzie zwykłymi wejściami gracza, więc obowiązuje ją cała fizyka gry. */
public final class BotInput extends KeyboardInput {
    private final GameOptions options;
    private final Runnable takeover;
    public int forward, side; // side: 1 = w lewo
    public boolean jump, sneak, sprint;

    public BotInput(GameOptions options, Runnable takeover) {
        super(options);
        this.options = options;
        this.takeover = takeover;
    }

    public void stop() {
        forward = 0;
        side = 0;
        jump = false;
        sprint = false;
    }

    @Override
    public void tick() {
        if (options.forwardKey.isPressed() || options.backKey.isPressed()
                || options.leftKey.isPressed() || options.rightKey.isPressed()) {
            takeover.run(); // gracz chwycił za klawisze - oddajemy sterowanie
        }
        playerInput = new PlayerInput(forward > 0, forward < 0, side > 0, side < 0, jump, sneak, sprint);
        movementForward = forward;
        movementSideways = side;
    }
}
