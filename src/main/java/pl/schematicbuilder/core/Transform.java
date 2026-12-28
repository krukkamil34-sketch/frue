package pl.schematicbuilder.core;

/** Obrót (0-3 razy o 90 stopni w prawo) i odbicia. Najpierw odbicie, potem obrót - tak jak robi to gra. */
public record Transform(int quarterTurns, boolean flipX, boolean flipZ) {
    public static final Transform NONE = new Transform(0, false, false);

    public Transform {
        quarterTurns &= 3;
    }

    public boolean swapsAxes() {
        return (quarterTurns & 1) == 1;
    }

    /** Pozycja po przekształceniu -> x w pliku. w,l to wymiary pliku. */
    public int rawX(int x, int z, int w, int l) {
        int r = switch (quarterTurns) {
            case 1 -> z;
            case 2 -> w - 1 - x;
            case 3 -> w - 1 - z;
            default -> x;
        };
        return flipX ? w - 1 - r : r;
    }

    public int rawZ(int x, int z, int w, int l) {
        int r = switch (quarterTurns) {
            case 1 -> l - 1 - x;
            case 2 -> l - 1 - z;
            case 3 -> x;
            default -> z;
        };
        return flipZ ? l - 1 - r : r;
    }
}
