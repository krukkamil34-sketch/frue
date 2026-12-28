package pl.schematicbuilder.core;

import java.util.List;

/** Schemat w układzie pliku. Indeks komórki: x + z*width + y*width*length. */
public final class RawSchematic {
    public final String name;
    public final int width, height, length;
    /** Wersja danych gry, w której zapisano plik; -1 gdy nieznana. */
    public final int dataVersion;
    public final List<BlockSpec> palette;
    private final int[] data;

    public RawSchematic(String name, int width, int height, int length, int dataVersion, List<BlockSpec> palette, int[] data) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.length = length;
        this.dataVersion = dataVersion;
        this.palette = palette;
        this.data = data;
    }

    public int id(int x, int y, int z) {
        return data[x + z * width + y * width * length];
    }

    public BlockSpec get(int x, int y, int z) {
        return palette.get(id(x, y, z));
    }

    public int volume() {
        return data.length;
    }
}
