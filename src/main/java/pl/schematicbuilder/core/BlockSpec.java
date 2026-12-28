package pl.schematicbuilder.core;

import java.util.Map;
import java.util.TreeMap;

/** Opis stanu bloku niezależny od gry, np. minecraft:oak_stairs[facing=north,half=top]. */
public record BlockSpec(String name, Map<String, String> props) {
    public static final BlockSpec AIR = new BlockSpec("minecraft:air", Map.of());

    public static BlockSpec parse(String text) {
        String s = text.trim();
        int nbt = s.indexOf('{');
        if (nbt >= 0) s = s.substring(0, nbt);
        int open = s.indexOf('[');
        String name = open < 0 ? s : s.substring(0, open);
        if (name.indexOf(':') < 0) name = "minecraft:" + name;
        Map<String, String> props = new TreeMap<>();
        if (open >= 0) {
            int close = s.lastIndexOf(']');
            for (String part : s.substring(open + 1, close < open ? s.length() : close).split(",")) {
                int eq = part.indexOf('=');
                if (eq > 0) props.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
            }
        }
        return new BlockSpec(name, props);
    }

    public boolean isAir() {
        return name.equals("minecraft:air") || name.equals("minecraft:cave_air")
                || name.equals("minecraft:void_air") || name.equals("minecraft:structure_void");
    }

    @Override
    public String toString() {
        if (props.isEmpty()) return name;
        StringBuilder sb = new StringBuilder(name).append('[');
        props.forEach((k, v) -> sb.append(k).append('=').append(v).append(','));
        sb.setCharAt(sb.length() - 1, ']');
        return sb.toString();
    }
}
