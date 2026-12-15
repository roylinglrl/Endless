package dev.uidisplay;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = "ui_display", dist = Dist.CLIENT)
public final class UiDisplay {
    public UiDisplay(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, UiDisplayConfig.SPEC);
        if (ModList.get().isLoaded("endless")) NeoForge.EVENT_BUS.addListener(AffixColors::styleTooltip);
    }
}
