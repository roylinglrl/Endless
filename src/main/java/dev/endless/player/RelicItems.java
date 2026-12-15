package dev.endless.player;

import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredRegister;

final class RelicItems extends Item {
    private static final Map<String, String> LEGACY_ICONS = Map.of("thunder_conductor", "lightning_rod");

    private final Identifier relicId;

    private RelicItems(Properties properties, Identifier relicId) {
        super(properties);
        this.relicId = relicId;
    }

    static void register(DeferredRegister.Items items) {
        for (String path : LEGACY_ICONS.keySet().stream().sorted().toList()) {
            Identifier id = Identifier.fromNamespaceAndPath("endless", path);
            items.registerItem(path, properties -> new RelicItems(properties, id),
                    properties -> properties.stacksTo(1).overrideDescription(id.toLanguageKey("endless.relic", "name")));
        }
    }

    static boolean matchesLegacyIcon(Identifier relic, Identifier icon) {
        return relic.getNamespace().equals("endless") && icon.getNamespace().equals("minecraft")
                && icon.getPath().equals(LEGACY_ICONS.get(relic.getPath()));
    }

    @Override public InteractionResult use(Level level, Player user, InteractionHand hand) {
        if (!(user instanceof ServerPlayer player)) return level.dimension().equals(dev.endless.world.Arena.DIMENSION)
                ? InteractionResult.SUCCESS_SERVER : InteractionResult.PASS;
        if (RunRelics.run(player) == null) return InteractionResult.PASS;
        var relic = RunRelics.catalog(player).stream().filter(entry -> entry.id().equals(relicId)).findFirst();
        if (relic.isEmpty() || !RunRelics.grant(player, relic.get())) return InteractionResult.FAIL;
        if (ExpeditionKit.isStartingItem(user.getItemInHand(hand)) && ExpeditionKit.hasKit(player))
            ExpeditionKit.backup(player).putBoolean("starter_relic." + relicId, true);
        user.getItemInHand(hand).consume(1, user);
        return InteractionResult.SUCCESS_SERVER;
    }
}
