package dev.endless.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.endless.player.NaturalGemSockets;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.VillagerTrade;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VillagerTrade.class)
abstract class NewTradeSockets {
    @ModifyReturnValue(method = "getOffer", at = @At("RETURN"))
    private MerchantOffer endless$newOffer(MerchantOffer offer, LootContext context) {
        if (offer != null) NaturalGemSockets.create(offer.getResult(), context.getLevel(), context.getRandom()::nextLong);
        return offer;
    }
}
