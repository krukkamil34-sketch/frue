package pl.schematicbuilder.plan;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.datafixer.Schemas;
import net.minecraft.datafixer.TypeReferences;
import net.minecraft.datafixer.fix.BlockStateFlattening;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import pl.schematicbuilder.core.BlockSpec;

import java.util.Map;
import java.util.TreeMap;

/** Zamienia opisy z pliku na prawdziwe bloki, z aktualizacją nazw ze starszych wersji gry. */
public final class StateResolver {
    private StateResolver() {}

    /** Zwraca null, gdy tego bloku nie ma w tej wersji gry. */
    public static BlockState resolve(BlockSpec spec, int dataVersion) {
        NbtCompound tag = new NbtCompound();
        tag.putString("Name", spec.name());
        if (!spec.props().isEmpty()) {
            NbtCompound props = new NbtCompound();
            spec.props().forEach(props::putString);
            tag.put("Properties", props);
        }
        int now = SharedConstants.getGameVersion().getSaveVersion().getId();
        if (dataVersion > 0 && dataVersion < now) {
            try {
                NbtElement fixed = Schemas.getFixer().update(TypeReferences.BLOCK_STATE,
                        new Dynamic<NbtElement>(NbtOps.INSTANCE, tag), dataVersion, now).getValue();
                if (fixed instanceof NbtCompound c) tag = c;
            } catch (RuntimeException ignored) {
                // zostaje oryginalna nazwa
            }
        }
        Identifier id = Identifier.tryParse(tag.getString("Name"));
        if (id == null || !Registries.BLOCK.containsId(id)) return null;
        return NbtHelper.toBlockState(Registries.BLOCK, tag);
    }

    /** Tabela id:meta sprzed 1.13 jest wbudowana w grę. */
    public static BlockSpec legacy(int id, int meta) {
        if (id > 255) return BlockSpec.AIR;
        Dynamic<?> d = BlockStateFlattening.lookupState(id << 4 | meta);
        Object value = d.convert(NbtOps.INSTANCE).getValue();
        if (!(value instanceof NbtCompound tag)) return BlockSpec.AIR;
        Map<String, String> props = new TreeMap<>();
        NbtCompound p = tag.getCompound("Properties");
        for (String k : p.getKeys()) props.put(k, p.getString(k));
        return new BlockSpec(tag.getString("Name"), props);
    }
}
