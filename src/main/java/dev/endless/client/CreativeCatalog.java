package dev.endless.client;

import dev.endless.mixin.CreativeTabCache;
import dev.endless.player.ExpeditionCreativeTab;
import dev.endless.player.ItemUses;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class CreativeCatalog {
    public static void update(List<ItemStack> variants) {
        ExpeditionCreativeTab.setVariants(variants);
        // The next normal inventory tick rebuilds the open tab and vanilla's keyword search index together.
        CreativeTabCache.endless$setParameters(null);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ItemUses.disconnect();
        update(List.of());
    }
    private CreativeCatalog() {}
}
