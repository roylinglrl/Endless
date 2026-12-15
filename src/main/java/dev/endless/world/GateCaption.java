package dev.endless.world;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import dev.endless.ui.UiText;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

final class GateCaption {
    static void update(ServerLevel level,Encounters.Room room,int index,BlockPos pos,String destination){
        UUID id=UUID.nameUUIDFromBytes((room.generation()+"/gate/"+index).getBytes(StandardCharsets.UTF_8));
        var previous=level.getEntity(id);
        if(destination.isEmpty()){
            if(previous instanceof Display.TextDisplay)previous.discard();
            return;
        }
        var label=previous instanceof Display.TextDisplay existing?existing:new Display.TextDisplay(EntityTypes.TEXT_DISPLAY,level);
        if(destination.equals(label.getPersistentData().getStringOr("route_label","")))return;
        label.setUUID(id);
        label.snapTo(pos.getX()+.5,pos.getY()+.4,pos.getZ()+.5);
        var text=Component.empty().append(UiText.stageTheme(destination)).withStyle(ChatFormatting.GOLD);
        var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());
        label.saveWithoutId(output);
        output.store("text",ComponentSerialization.CODEC,text);
        output.putString("billboard","center");
        output.putBoolean("shadow",true);
        output.putInt("background",0x48000000);
        label.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
        label.getPersistentData().putString("route_label",destination);
        if(previous==null)level.addFreshEntity(label);
    }
    private GateCaption(){}
}
