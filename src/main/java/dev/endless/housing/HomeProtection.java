package dev.endless.housing;

import dev.endless.world.Hub;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

@EventBusSubscriber(modid = "endless")
public final class HomeProtection {
    private HomeProtection() {}
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) Homes.guard(p);
    }
    private static boolean blocked(Entity actor, BlockPos pos) {
        return actor instanceof ServerPlayer p && Homes.inHome(p) && Homes.atBlock(p, pos) == null;
    }
    @SubscribeEvent public static void breakBlock(BreakBlockEvent e) {
        if (blocked(e.getPlayer(), e.getPos())) e.setCanceled(true);
    }
    @SubscribeEvent public static void placeBlock(BlockEvent.EntityPlaceEvent e) {
        if (blocked(e.getEntity(),e.getPos()) || (e instanceof BlockEvent.EntityMultiPlaceEvent multi
                && multi.getReplacedBlockSnapshots().stream().anyMatch(s -> blocked(e.getEntity(),s.getPos())))) e.setCanceled(true);
    }
    @SubscribeEvent public static void interact(PlayerInteractEvent.RightClickBlock e) {
        var actor = e.getEntity();
        if (blocked(actor, e.getPos()) || (e.getItemStack().getItem() instanceof BucketItem && e.getFace() != null
                && blocked(actor, e.getPos().relative(e.getFace())))) {
            e.setCancellationResult(InteractionResult.FAIL);
            e.setCanceled(true);
        }
    }
    @SubscribeEvent public static void useEntity(PlayerInteractEvent.EntityInteract e) {
        if (blocked(e.getEntity(), e.getTarget().blockPosition())) e.setCanceled(true);
    }
    @SubscribeEvent public static void attack(AttackEntityEvent e) {
        if (blocked(e.getEntity(), e.getTarget().blockPosition())) e.setCanceled(true);
    }
    @SubscribeEvent public static void explosion(ExplosionEvent.Detonate e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !level.dimension().equals(Homes.DIMENSION)) return;
        var actor = e.getExplosion().getIndirectSourceEntity();
        var land = HomeLand.of(level.getServer());
        var owner = actor instanceof ServerPlayer ? actor.getUUID() : land.ownerAt(BlockPos.containing(e.getExplosion().center()));
        e.getAffectedBlocks().removeIf(pos -> !java.util.Objects.equals(owner, land.ownerAt(pos)));
        e.getAffectedEntities().removeIf(entity -> !java.util.Objects.equals(owner, land.ownerAt(entity.blockPosition())));
    }
    @SubscribeEvent public static void rescue(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !Homes.inHome(p)) return;
        e.setCanceled(true);
        p.setHealth(p.getMaxHealth());
        p.clearFire();
        p.setAirSupply(p.getMaxAirSupply());
        p.removeAllEffects();
        try { Homes.enter(p); }
        catch (IllegalStateException unavailable) { Hub.camp(p); p.setGameMode(GameType.ADVENTURE); }
    }
}
