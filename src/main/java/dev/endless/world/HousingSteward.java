package dev.endless.world;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;

public final class HousingSteward {
    private static final UUID ID = UUID.fromString("a21524c3-c301-4d4d-a9e2-2b1797975731");
    private static final BlockPos DESK = new BlockPos(5, HarborTerrain.BASE + 1, -4);

    public static boolean isSteward(Entity entity) {
        return entity instanceof Villager && ID.equals(entity.getUUID()) && entity.level().dimension().equals(Hub.DIMENSION);
    }

    public static boolean nearby(ServerPlayer player) {
        if (!Hub.inCamp(player)) return false;
        var steward = player.level().getEntity(ID);
        return steward != null && steward.isAlive() && player.isWithinEntityInteractionRange(steward, 1.0);
    }

    public static void maintain(ServerLevel hub) {
        if (hub == null || hub.players().isEmpty() || !hub.areEntitiesLoaded(ChunkPos.pack(DESK))) return;
        var existing = hub.getEntity(ID);
        if (existing != null && !(existing instanceof Villager)) return;
        Villager npc = (Villager) existing;
        if (npc == null) {
            npc = EntityTypes.VILLAGER.create(hub, EntitySpawnReason.EVENT);
            if (npc == null) return;
            npc.setUUID(ID);
            npc.setVillagerData(npc.getVillagerData().withProfession(hub.registryAccess(), VillagerProfession.CARTOGRAPHER));
            npc.setCustomName(Component.translatable("endless.station.housing"));
            npc.setCustomNameVisible(true);
            npc.setPermanentlyInvulnerable(true);
            npc.setNoAi(true);
            npc.setPersistenceRequired();
            position(npc);
            hub.addFreshEntity(npc);
        } else if (npc.distanceToSqr(DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 0.5) > 0.25) {
            position(npc);
        }
    }

    private static void position(Villager npc) {
        npc.snapTo(DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 0.5, 48, 0);
        npc.setYBodyRot(48);
        npc.setYHeadRot(48);
    }

    private HousingSteward() {}
}
