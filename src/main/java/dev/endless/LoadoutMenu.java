package dev.endless;

import dev.endless.player.StarterKits;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import dev.endless.ui.UiText;
import java.util.ArrayList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import static dev.endless.ui.UiText.tr;

final class LoadoutMenu {
    private static final int PAGE_SIZE = 8;
    private final EndlessWorld world;
    private final AdventureDialogs dialogs;

    LoadoutMenu(EndlessWorld world, AdventureDialogs dialogs) {
        this.world = world;
        this.dialogs = dialogs;
    }

    void open(ServerPlayer p, int page, Runnable back, Runnable selectedPage) {
        world.requireCity(p);
        var kits = StarterKits.list(p);
        var selected = StarterKits.selected(p);
        var buttons = new ArrayList<Button>();
        int last = Math.max(0,(kits.size()-1)/PAGE_SIZE);
        int current = Math.min(page,last);
        Runnable list = () -> open(p,current,back,selectedPage);
        for (var kit : kits.stream().skip((long)current*PAGE_SIZE).limit(PAGE_SIZE).toList()) {
            var name = kit.displayName();
            var label = selected != null && selected.id().equals(kit.id()) ? tr("selected",name) : name;
            var contents = new ArrayList<Component>();
            if (!kit.description().isBlank()) contents.add(kit.displayDescription());
            for (var entry : kit.entries()) {
                var stack = entry.stack();
                contents.add(tr("kit_slot",stack.getHoverName(),stack.getCount(),slotName(entry.slot())));
            }
            var action = new Button(label,() -> {
                world.requireCity(p);
                var live = StarterKits.list(p).stream().filter(value -> value.id().equals(kit.id())).findFirst().orElse(null);
                if (live != kit) { list.run(); return; }
                var old = StarterKits.selected(p);
                StarterKits.select(p,kit.id());
                if (old == null || !old.id().equals(kit.id())) world.lobby.unready(p.getUUID());
                selectedPage.run();
            });
            buttons.add(action.icon(icon(kit),UiText.join("\n",contents)));
        }
        AdventureDialogs.paginate(buttons, current, last + 1, n -> open(p, n, back, selectedPage));
        buttons.add(AdventureMenu.back(back));
        dialogs.openSetup(p,tr("select_kit"),kits.isEmpty() ? tr("no_kits") : Component.empty(),buttons,Component.empty());
    }

    static ItemStack icon(StarterKits.Kit kit) {
        return kit.entries().stream().filter(e -> e.slot()==0).findFirst().orElse(kit.entries().getFirst()).stack();
    }

    private static Component slotName(int slot) {
        return switch (slot) {
            case 36 -> tr("slot.feet"); case 37 -> tr("slot.legs"); case 38 -> tr("slot.chest");
            case 39 -> tr("slot.head"); case 40 -> tr("slot.offhand");
            default -> slot < 9 ? tr("slot.hotbar",slot+1) : tr("slot.inventory");
        };
    }
}
