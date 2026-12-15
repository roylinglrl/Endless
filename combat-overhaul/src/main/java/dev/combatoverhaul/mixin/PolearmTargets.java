package dev.combatoverhaul.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import dev.combatoverhaul.WeaponFamily;
import java.util.Collection;
import java.util.Comparator;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({PiercingWeapon.class, KineticWeapon.class})
abstract class PolearmTargets {
    @ModifyExpressionValue(method={"attack","damageEntities"}, at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/projectile/ProjectileUtil;getHitEntitiesAlong(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/component/AttackRange;Ljava/util/function/Predicate;Lnet/minecraft/world/level/ClipContext$Block;)Lcom/mojang/datafixers/util/Either;"))
    private Either<BlockHitResult, Collection<EntityHitResult>> combat_overhaul$nearest(
            Either<BlockHitResult, Collection<EntityHitResult>> hits, @Local(argsOnly=true) LivingEntity attacker,
            @Local(argsOnly=true) EquipmentSlot slot) {
        if (!(attacker instanceof Player) || WeaponFamily.of(attacker.getItemBySlot(slot)) != WeaponFamily.POLEARM) return hits;
        var eye = attacker.getEyePosition();
        return hits.mapRight(list -> list.stream().min(Comparator
                .comparingDouble((EntityHitResult hit) -> eye.distanceToSqr(hit.getLocation()))
                .thenComparingInt(hit -> hit.getEntity().getId())).stream().toList());
    }
}
