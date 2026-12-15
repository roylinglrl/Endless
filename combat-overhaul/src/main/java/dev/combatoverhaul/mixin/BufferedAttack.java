package dev.combatoverhaul.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface BufferedAttack {
    @Invoker("startAttack")
    boolean combat_overhaul$startAttack();
}
