package dev.combatoverhaul.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface SelectedSlotSync {
    @Invoker("ensureHasSentCarriedItem")
    void combat_overhaul$syncSlot();
}
