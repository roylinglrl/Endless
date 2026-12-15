package dev.endless.client;

import dev.endless.housing.RoomModel;
import dev.endless.ui.HomePlan;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

/** Client-thread cache for the currently open planner. Placed rooms are scoped to its viewport. */
@EventBusSubscriber(modid = "endless", value = Dist.CLIENT)
public final class HomePlanModels {
    private static long session;
    private static long closed;
    private static final Map<Identifier, RoomModel> templates = new LinkedHashMap<>(32, .75f, true);
    private static final Set<Identifier> requested = new HashSet<>();
    private static final Set<Long> visible = new HashSet<>();
    private static final Map<Long, RoomModel> placed = new HashMap<>();

    public static boolean begin(HomePlan.View v) {
        if (v.id() == closed) return false;
        if (session != v.id()) {
            clear(session);
            session = v.id();
        }
        visible.clear();
        for (var t : v.rooms()) visible.add(ChunkPos.pack(t.x(), t.z()));
        placed.keySet().retainAll(visible);
        return true;
    }

    public static void clear(long id) {
        if (id != session) return;
        if (session != 0) closed = session;
        session = 0;
        templates.clear();
        requested.clear();
        placed.clear();
        visible.clear();
        HomeSceneRenderer.clear();
    }

    @SubscribeEvent public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event) {
        clear(session);
        closed = 0;
    }

    public static void receive(HomePlan.Model m) {
        if (m.id() != session) return;
        if (m.placed()) {
            long position = ChunkPos.pack(m.x(), m.z());
            if (visible.contains(position)) placed.put(position, m.model());
        } else {
            requested.remove(m.template());
            templates.put(m.template(), m.model());
            if (templates.size() > 128) templates.remove(templates.keySet().iterator().next());
        }
    }

    public static RoomModel room(long id, int x, int z) {
        return id == session ? placed.get(ChunkPos.pack(x, z)) : null;
    }

    public static RoomModel template(long id, Identifier type) {
        return id == session ? templates.get(type) : null;
    }

    public static void request(long id, Identifier type) {
        if (id == session && !templates.containsKey(type) && requested.add(type))
            ClientPacketDistributor.sendToServer(new HomePlan.Action(id, HomePlan.MODEL, 0, 0, 0, type));
    }

    private HomePlanModels() {}
}
