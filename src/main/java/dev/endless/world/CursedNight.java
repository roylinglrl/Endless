package dev.endless.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.MoonPhase;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector4f;
import static net.minecraft.world.attribute.EnvironmentAttributes.*;

/** All parties share a clock. Apply the night after the overworld timeline, by position. */
public final class CursedNight {
    private record Region(int x,int z) {
        boolean contains(Vec3 p) {
            return p.x>=x-16 && p.z>=z-16 && p.x<x+ForestMap.SIZE+16 && p.z<z+ForestMap.SIZE+16;
        }
    }
    private static volatile Region client;
    public static void setClientRegion(int x,int z,boolean cursed) {
        client=cursed?new Region(x,z):null;
    }
    private static <T> void night(EnvironmentAttributeSystem.Builder builder,EnvironmentAttribute<T> key,T value) {
        builder.addPositionalLayer(key,(original,pos,weights)->{
            var area=client;
            return area!=null && area.contains(pos)?value:original;
        });
    }
    public static void install(EnvironmentAttributeSystem.Builder builder,Level level) {
        if(level.dimension()==BuildingStudio.DIMENSION) {
            builder.addPositionalLayer(SUN_ANGLE,(v,p,w)->0f);
            builder.addPositionalLayer(STAR_BRIGHTNESS,(v,p,w)->0f);
            builder.addPositionalLayer(SKY_LIGHT_FACTOR,(v,p,w)->1f);
            builder.addPositionalLayer(SKY_LIGHT_COLOR,(v,p,w)->new Vector3f(1f));
            builder.addPositionalLayer(SKY_COLOR,(v,p,w)->new Vector3f(.47f,.67f,1f));
            return;
        }
        if(level.dimension()!=Arena.DIMENSION) return;
        if(level instanceof ServerLevel server) {
            builder.addPositionalLayer(MONSTERS_BURN,(burn,pos,weights)->{
                if(!burn) return false;
                var room=Encounters.of(server).at(BlockPos.containing(pos));
                return room==null || !room.data().getBooleanOr("cursed_forest",false);
            });
            return;
        }
        night(builder,SUN_ANGLE,153f);
        night(builder,MOON_ANGLE,333f);
        night(builder,MOON_PHASE,MoonPhase.FULL_MOON);
        night(builder,STAR_ANGLE,153f);
        night(builder,STAR_BRIGHTNESS,.8f);
        night(builder,SUNRISE_SUNSET_COLOR,new Vector4f(0));
        night(builder,CLOUD_COLOR,new Vector4f(.12f,.11f,.21f,.48f));
        night(builder,SKY_COLOR,new Vector3f(.033f,.026f,.092f));
        night(builder,SKY_LIGHT_FACTOR,.27f);
        night(builder,SKY_LIGHT_COLOR,new Vector3f(.48f,.56f,1f));
        night(builder,FOG_START_DISTANCE,3f);
        night(builder,FOG_END_DISTANCE,83f);
        night(builder,FOG_COLOR,new Vector3f(.12f,.135f,.205f));
        night(builder,WATER_FOG_COLOR,new Vector3f(.04f,.145f,.16f));
    }
}
