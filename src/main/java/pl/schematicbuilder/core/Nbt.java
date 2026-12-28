package pl.schematicbuilder.core;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Mały czytnik NBT z twardymi limitami, żeby uszkodzony lub złośliwy plik nie zawiesił gry. */
public final class Nbt {
    private static final int MAX_DEPTH = 64;
    private final DataInputStream in;
    private long budget;

    private Nbt(InputStream in, long budget) {
        this.in = new DataInputStream(in);
        this.budget = budget;
    }

    public static Map<String, Object> read(Path file, long maxBytes) throws IOException {
        try (InputStream raw = Files.newInputStream(file)) {
            return read(raw, maxBytes);
        }
    }

    public static Map<String, Object> read(InputStream raw, long maxBytes) throws IOException {
        BufferedInputStream buffered = new BufferedInputStream(raw, 1 << 16);
        buffered.mark(2);
        int a = buffered.read(), b = buffered.read();
        buffered.reset();
        InputStream src = a == 0x1f && b == 0x8b ? new BufferedInputStream(new GZIPInputStream(buffered), 1 << 16) : buffered;
        Nbt nbt = new Nbt(src, maxBytes);
        if (nbt.in.read() != 10) throw new IOException("To nie jest plik NBT");
        nbt.in.readUTF();
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) nbt.payload(10, 0);
        return root;
    }

    private void take(long bytes) throws IOException {
        budget -= bytes;
        if (budget < 0) throw new IOException("Plik jest za duży");
    }

    private int length(int elementSize) throws IOException {
        int n = in.readInt();
        if (n < 0) throw new IOException("Uszkodzony plik NBT (ujemna długość)");
        take((long) n * elementSize);
        return n;
    }

    private Object payload(int type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Uszkodzony plik NBT (zbyt głęboki)");
        take(8);
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: {
                int n = length(1);
                byte[] data = in.readNBytes(n);
                if (data.length != n) throw new EOFException("Plik jest ucięty");
                return data;
            }
            case 8: {
                String s = in.readUTF();
                take(s.length() * 2L);
                return s;
            }
            case 9: {
                int t = in.readUnsignedByte();
                int n = in.readInt();
                if (n <= 0) return new ArrayList<>();
                if (t == 0) throw new IOException("Uszkodzona lista NBT");
                List<Object> list = new ArrayList<>(Math.min(n, 4096));
                for (int i = 0; i < n; i++) list.add(payload(t, depth + 1));
                return list;
            }
            case 10: {
                Map<String, Object> map = new LinkedHashMap<>();
                while (true) {
                    int t = in.readUnsignedByte();
                    if (t == 0) return map;
                    String name = in.readUTF();
                    take(32 + name.length() * 2L);
                    map.put(name, payload(t, depth + 1));
                }
            }
            case 11: {
                int n = length(4);
                int[] data = new int[n];
                for (int i = 0; i < n; i++) data[i] = in.readInt();
                return data;
            }
            case 12: {
                int n = length(8);
                long[] data = new long[n];
                for (int i = 0; i < n; i++) data[i] = in.readLong();
                return data;
            }
            default: throw new IOException("Nieznany typ NBT: " + type);
        }
    }

    // --- wygodne odczyty ---
    @SuppressWarnings("unchecked")
    public static Map<String, Object> compound(Map<String, Object> m, String key) {
        return m.get(key) instanceof Map<?, ?> c ? (Map<String, Object>) c : null;
    }

    public static int integer(Map<String, Object> m, String key, int def) {
        return m.get(key) instanceof Number n ? n.intValue() : def;
    }
}
