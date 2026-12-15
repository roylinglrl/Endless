package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.ui.UiText;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

@EventBusSubscriber(modid = "endless")
public final class StarterKits {
    private static final String SELECTION = "endless:selected_kit";

    public record Entry(int slot, ItemStack stack) {
        private static final Codec<Entry> CODEC = RecordCodecBuilder.<Entry>create(i -> i.group(
                Codec.intRange(0, Inventory.SLOT_OFFHAND).fieldOf("slot").forGetter(Entry::slot),
                ItemStack.CODEC.validate(ItemStack::validateStrict).fieldOf("stack").forGetter(Entry::stack)
        ).apply(i, Entry::new)).validate(entry -> {
            if (entry.stack.isEmpty()) return DataResult.error(() -> "The kit item must be non-empty");
            if (entry.slot >= Inventory.INVENTORY_SIZE && entry.slot < Inventory.SLOT_OFFHAND) {
                EquipmentSlot slot = RolledGear.armorSlot(entry.stack);
                if (slot == null || slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR
                        || slot.getIndex(Inventory.INVENTORY_SIZE) != entry.slot || entry.stack.getCount() != 1) {
                    return DataResult.error(() -> "Item cannot be worn in player armor slot " + entry.slot);
                }
            }
            return DataResult.success(entry);
        });

        public Entry { stack = stack.copy(); }
        @Override public ItemStack stack() { return stack.copy(); }
    }

    public record Kit(Identifier id, String name, String description, List<Entry> entries) {
        public Kit { entries = List.copyOf(entries); }
        public MutableComponent displayName() {
            return UiText.catalog("starter_kits",id,"",name);
        }
        public MutableComponent displayDescription() {
            return UiText.catalog("starter_kits",id,".description",description);
        }
    }

    private record Definition(String name, String description, List<Entry> entries) {
        private static final Codec<Definition> CODEC = RecordCodecBuilder.<Definition>create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Definition::name),
                Codec.STRING.fieldOf("description").forGetter(Definition::description),
                Entry.CODEC.listOf().fieldOf("entries").forGetter(Definition::entries)
        ).apply(i, Definition::new)).validate(def -> {
            if (def.name.isBlank()) return DataResult.error(() -> "The kit needs a display name");
            if (def.entries.isEmpty() || def.entries.size() > Inventory.SLOT_OFFHAND + 1) {
                return DataResult.error(() -> "Expected 1–41 inventory entries");
            }
            var occupied = new HashSet<Integer>();
            for (var entry : def.entries) {
                if (!occupied.add(entry.slot())) return DataResult.error(() -> "Duplicate kit slot " + entry.slot());
            }
            return DataResult.success(def);
        });
    }

    private static final DataCatalog<Definition, Map<Identifier, Kit>> CATALOG =
            new DataCatalog<>("starter_kits", Definition.CODEC, definitions -> {
                var kits = new LinkedHashMap<Identifier, Kit>();
                definitions.forEach((id, def) -> kits.put(id, new Kit(id, def.name, def.description, def.entries)));
                return Collections.unmodifiableMap(kits);
            });

    private StarterKits() {}

    @SubscribeEvent
    public static void register(AddServerReloadListenersEvent event) {
        CATALOG.register(event);
    }

    public static List<Kit> list(ServerPlayer player) {
        return CATALOG.get(player).values().stream().filter(kit -> Research.allowed(player, "kit", kit.id())).toList();
    }

    public static Kit selected(ServerPlayer player) {
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var id = Identifier.tryParse(data.getStringOr(SELECTION, ""));
        return id == null || !Research.allowed(player, "kit", id) ? null : CATALOG.get(player).get(id);
    }

    public static void select(ServerPlayer player, Identifier id) {
        if (!CATALOG.get(player).containsKey(id) || !Research.allowed(player, "kit", id)) throw new IllegalStateException("套装尚未解锁或已变更");
        var data = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        data.putString(SELECTION, id.toString());
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
    }
}
