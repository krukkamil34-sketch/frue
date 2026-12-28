package pl.schematicbuilder.core;

/** Rysuje rzut izometryczny schematu do tablicy ARGB. Działa w wątku w tle. */
public final class IsoRenderer {
    public interface Colors {
        /** Kolor RGB bloku w (x,y,z) albo -1, gdy pusto. */
        int at(int x, int y, int z);
    }

    private IsoRenderer() {}

    public static int[] render(Colors src, int w, int h, int l, int view, int maxLayer, int size) {
        int[] px = new int[size * size];
        boolean swap = (view & 1) == 1;
        int a = swap ? l : w, b = swap ? w : l;
        int top = Math.min(h, maxLayer);
        // Piksele na jedną komórkę: sx poziomo, sx/2 w głąb, sx w górę.
        double unit = Math.min((size - 4) / (double) (a + b), (size - 4) / ((a + b) / 2.0 + h));
        double cx = size / 2.0 + (b - a) * unit / 2, cy = (size + h * unit - (a + b) * unit / 2) / 2;
        for (int y = 0; y < top; y++) for (int j = 0; j < b; j++) for (int i = 0; i < a; i++) {
            int c = color(src, w, l, view, i, y, j);
            if (c < 0) continue;
            boolean up = y + 1 >= top || color(src, w, l, view, i, y + 1, j) < 0;
            boolean right = i + 1 >= a || color(src, w, l, view, i + 1, y, j) < 0;
            boolean left = j + 1 >= b || color(src, w, l, view, i, y, j + 1) < 0;
            if (!up && !right && !left) continue;
            double x0 = cx + (i - j) * unit, y0 = cy + (i + j) * unit / 2 - (y + 1) * unit;
            int minX = (int) Math.floor(x0 - unit), maxX = (int) Math.ceil(x0 + unit);
            int minY = (int) Math.floor(y0), maxY = (int) Math.ceil(y0 + 2 * unit);
            for (int py = Math.max(0, minY); py <= Math.min(size - 1, maxY); py++) {
                for (int qx = Math.max(0, minX); qx <= Math.min(size - 1, maxX); qx++) {
                    double u = (qx + 0.5 - x0) / unit, v = (py + 0.5 - y0) / unit;
                    double edge = Math.abs(u) / 2;
                    if (Math.abs(u) > 1 || v < edge || v > 2 - edge) continue;
                    double shade;
                    if (v <= 1 - edge) {
                        if (!up) continue;
                        shade = 1;
                    } else if (u >= 0) {
                        if (!right) continue;
                        shade = 0.62;
                    } else {
                        if (!left) continue;
                        shade = 0.8;
                    }
                    int r = (int) ((c >> 16 & 255) * shade), g = (int) ((c >> 8 & 255) * shade), bl = (int) ((c & 255) * shade);
                    px[py * size + qx] = 0xFF000000 | r << 16 | g << 8 | bl;
                }
            }
        }
        return px;
    }

    private static int color(Colors src, int w, int l, int view, int i, int y, int j) {
        return switch (view & 3) {
            case 1 -> src.at(j, y, l - 1 - i);
            case 2 -> src.at(w - 1 - i, y, l - 1 - j);
            case 3 -> src.at(w - 1 - j, y, i);
            default -> src.at(i, y, j);
        };
    }
}
