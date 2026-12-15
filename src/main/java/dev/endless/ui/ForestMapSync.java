package dev.endless.ui;

import dev.endless.client.ForestMapHud;
import dev.endless.world.ForestChart;
import dev.endless.world.ForestMap;
import java.util.ArrayList;
import java.util.List;
import java.util.BitSet;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="endless")
public record ForestMapSync(int originX,int originZ,ForestChart chart,boolean cursed) implements CustomPacketPayload {
    public static final ForestMapSync CLEAR=new ForestMapSync(0,0,null,false);
    private static final Type<ForestMapSync> TYPE=new Type<>(Identifier.parse("endless:forest_map"));
    private static final StreamCodec<RegistryFriendlyByteBuf,ForestMapSync> CODEC=StreamCodec.of((b,v)->{
        b.writeBoolean(v.chart!=null);
        if(v.chart==null) return;
        b.writeInt(v.originX);
        b.writeInt(v.originZ);
        b.writeBoolean(v.cursed);
        b.writeBytes(v.chart.terrain());
        b.writeVarInt(v.chart.marks().size());
        for(var mark:v.chart.marks()) {
            b.writeVarInt(mark.pos());
            b.writeEnum(mark.symbol());
            b.writeEnum(mark.feature());
        }
    },b->{
        if(!b.readBoolean()) return CLEAR;
        int x=b.readInt(),z=b.readInt();
        boolean cursed=b.readBoolean();
        byte[] terrain=new byte[ForestChart.SIDE*ForestChart.SIDE];
        b.readBytes(terrain);
        int count=b.readVarInt();
        if(count<0 || count>256) throw new IllegalArgumentException("Invalid marker count");
        var marks=new ArrayList<ForestChart.Mark>(count);
        for(int i=0;i<count;i++) {
            int pos=b.readVarInt();
            if(pos<0 || pos>=ForestMap.SIZE*ForestMap.SIZE) throw new IllegalArgumentException("Invalid marker");
            marks.add(new ForestChart.Mark(pos,b.readEnum(ForestChart.Symbol.class),b.readEnum(ForestMap.Feature.class)));
        }
        return new ForestMapSync(x,z,new ForestChart(terrain,List.copyOf(marks)),cursed);
    });

    @Override public Type<ForestMapSync> type() { return TYPE; }

    // Mark indices refer only to the public chart. Never transmit hidden chest positions.
    public record Progress(int originX,int originZ,BitSet completed) implements CustomPacketPayload {
        private static final Type<Progress> TYPE=new Type<>(Identifier.parse("endless:forest_progress"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Progress> CODEC=StreamCodec.of((b,v)->{
            b.writeInt(v.originX);
            b.writeInt(v.originZ);
            b.writeFixedBitSet(v.completed,256);
        },b->new Progress(b.readInt(),b.readInt(),b.readFixedBitSet(256)));
        @Override public Type<Progress> type() { return TYPE; }
    }

    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE,CODEC,(packet,context)->ForestMapHud.receive(packet))
                .playToClient(Progress.TYPE,Progress.CODEC,(packet,context)->ForestMapHud.progress(packet));
    }
}
