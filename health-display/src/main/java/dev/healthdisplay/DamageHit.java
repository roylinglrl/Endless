package dev.healthdisplay;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public record DamageHit(ResourceKey<Level> dimension, int target, Vec3 head, float amount, int rgb) implements CustomPacketPayload {
    public static final Type<DamageHit> TYPE = new Type<>(Identifier.parse("health_display:hit"));
    static final StreamCodec<RegistryFriendlyByteBuf, DamageHit> CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), DamageHit::dimension,
            ByteBufCodecs.VAR_INT, DamageHit::target, Vec3.STREAM_CODEC, DamageHit::head,
            ByteBufCodecs.FLOAT, DamageHit::amount, ByteBufCodecs.INT, DamageHit::rgb, DamageHit::new);

    @Override public Type<DamageHit> type() { return TYPE; }
}
