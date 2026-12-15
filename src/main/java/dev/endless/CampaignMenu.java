package dev.endless;

import dev.endless.player.ArsenalItems;
import dev.endless.run.Campaign;
import dev.endless.run.RouteRules;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import dev.endless.ui.UiText;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import static dev.endless.ui.UiText.tr;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

final class CampaignMenu {
    private static final String KEY = "endless:campaign_settings";
    private CampaignMenu() {}

    static Campaign.Opening opening(ServerPlayer p) {
        var tag=p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(KEY);
        if(tag.getBooleanOr("cursed_forest",false)) return Campaign.Opening.CURSED_FOREST;
        if(tag.getBooleanOr("deep_mine",false)) return Campaign.Opening.DEEP_MINE;
        return tag.getBooleanOr("snow_mirror",false) ? Campaign.Opening.SNOW_MIRROR : Campaign.Opening.FOREST;
    }

    static Campaign settings(ServerPlayer p) {
        var tag = p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getCompoundOrEmpty(KEY);
        String pace = allowed(tag, "pace", Campaign.PACES);
        var timing = RouteRules.current(p.level().getServer()).paces().get(pace);
        int rank = tag.contains("difficulty") ? Math.clamp(tag.getIntOr("difficulty", 0),0,21) : 1;
        var rules = Campaign.RULES.stream().filter(rule -> tag.getBooleanOr(rule, false)).toList();
        return new Campaign(pace, timing.stages(), rank, allowed(tag,"mode",Campaign.MODES),
                rules, allowed(tag,"weapon",Campaign.WEAPONS), tag.getBooleanOr("unanimous", false));
    }

    private static String allowed(CompoundTag tag, String key, List<String> choices) {
        String value = tag.getStringOr(key, "");
        return choices.contains(value) ? value : choices.getFirst();
    }

    static Component label(String id) { return tr("campaign."+id); }

    static Component difficulty(int rank) {
        return switch (rank) {
            case 0 -> tr("difficulty.easy");
            case 1 -> tr("difficulty.normal");
            case 2 -> tr("difficulty.hard");
            case 21 -> tr("difficulty.calamity");
            default -> tr(rank < 9 ? "difficulty.expert" : rank < 15 ? "difficulty.death" : "difficulty.inferno", 1+(rank-3)%6);
        };
    }

    static Component ruleNames(List<String> rules) { return UiText.join(" · ",rules.stream().map(CampaignMenu::label).toList()); }

    static ItemLike difficultyIcon(int rank) {
        if (rank < 3) return List.of(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD).get(rank);
        if (rank < 9) return Items.GOLDEN_SWORD;
        if (rank < 15) return Items.DIAMOND_SWORD;
        return rank < 21 ? Items.NETHERITE_SWORD : Items.NETHER_STAR;
    }

    static void chooseDifficulty(EndlessWorld world, AdventureDialogs dialogs, ServerPlayer p, Runnable done, Runnable back) {
        chooseDifficulty(world, dialogs, p, settings(p).difficulty() / 8, done, back);
    }

    private static void chooseDifficulty(EndlessWorld world, AdventureDialogs dialogs, ServerPlayer p, int page, Runnable done, Runnable back) {
        requireLeader(world, p);
        var current = settings(p);
        int selected = current.difficulty();
        var id = p.getUUID();
        int partySize = world.lobby.joined(id) ? world.lobby.members(world.lobby.leaderOf(id)).size() : 1;
        var buttons = new ArrayList<Button>();
        for (int i = page * 8; i < Math.min(22, (page + 1) * 8); i++) {
            int rank = i;
            var caption = rank == selected ? tr("selected", difficulty(rank)) : difficulty(rank);
            buttons.add(new Button(caption, () -> {
                requireLeader(world, p);
                if (settings(p).difficulty() != rank) edit(world, p, tag -> tag.putInt("difficulty", rank));
                done.run();
            }).icon(difficultyIcon(rank),DifficultyPreview.tooltip(rank,partySize,current.rules().contains("life_contract"))));
        }
        AdventureDialogs.paginate(buttons, page, Math.ceilDiv(22, 8), n -> chooseDifficulty(world, dialogs, p, n, done, back));
        buttons.add(AdventureMenu.back(back));
        dialogs.openSetup(p, tr("select_difficulty"), Component.empty(), buttons, Component.empty());
    }

    static Component describe(Campaign c) {
        var length = c.mode().equals("endless") ? label("endless") : tr("stages",c.stages());
        var result = tr("settings_summary",label(c.mode()),difficulty(c.difficulty()),label(c.pace()),length);
        if (!c.rules().isEmpty()) result.append("\n").append(ruleNames(c.rules()));
        return result;
    }

    static void open(EndlessWorld world, AdventureDialogs dialogs, ServerPlayer p, Runnable back) {
        requireLeader(world,p);
        var c = settings(p);
        var buttons = new ArrayList<Button>();
        Runnable reopen = () -> open(world,dialogs,p,back);
        Consumer<Consumer<CompoundTag>> update = change -> { edit(world,p,change); reopen.run(); };
        buttons.add(new Button(tr("difficulty_value",difficulty(c.difficulty())), () -> chooseDifficulty(world,dialogs,p,reopen,reopen))
                .icon(difficultyIcon(c.difficulty()),DifficultyPreview.tooltip(c.difficulty(),
                        world.lobby.joined(p.getUUID()) ? world.lobby.members(p.getUUID()).size() : 1,
                        c.rules().contains("life_contract"))));
        buttons.add(new Button(tr("mode_value",label(c.mode())), () -> choices(dialogs,p,"mode",Campaign.MODES,
                c.mode(),0,k -> update.accept(tag -> tag.putString("mode",k)),reopen)).icon(Items.COMPASS));
        buttons.add(new Button(tr("pace_value",label(c.pace())), () -> choices(dialogs,p,"pace",Campaign.PACES,
                c.pace(),0,k -> update.accept(tag -> tag.putString("pace",k)),reopen)).icon(Items.CLOCK));
        buttons.add(new Button(tr("rules_count",c.rules().size()),() -> rules(world,dialogs,p,reopen)).icon(Items.WRITABLE_BOOK));
        if (c.mode().equals("weapon")) buttons.add(new Button(tr("weapon_value",label(c.weaponFamily())), () ->
                choices(dialogs,p,"weapon",Campaign.WEAPONS,c.weaponFamily(),Campaign.WEAPONS.indexOf(c.weaponFamily()) / 8,
                        k -> update.accept(tag -> tag.putString("weapon",k)),reopen)).icon(ArsenalItems.TRAIL_SWORD.get()));
        var opening=opening(p);
        var next=switch(opening) {
            case FOREST -> Campaign.Opening.SNOW_MIRROR;
            case SNOW_MIRROR -> Campaign.Opening.DEEP_MINE;
            case DEEP_MINE -> Campaign.Opening.CURSED_FOREST;
            case CURSED_FOREST -> Campaign.Opening.FOREST;
        };
        if (!c.mode().equals("boss_rush")) buttons.add(new Button(tr(opening.label), () -> update.accept(tag -> {
            tag.remove("open_forest");
            tag.putBoolean("snow_mirror",next==Campaign.Opening.SNOW_MIRROR);
            tag.putBoolean("cursed_forest",next==Campaign.Opening.CURSED_FOREST);
            tag.putBoolean("deep_mine",next==Campaign.Opening.DEEP_MINE);
        })).icon(opening==Campaign.Opening.CURSED_FOREST ? Items.SOUL_LANTERN : opening==Campaign.Opening.DEEP_MINE ? Items.MINECART : opening==Campaign.Opening.SNOW_MIRROR ? Items.SPRUCE_SAPLING : Items.OAK_SAPLING));
        buttons.add(new Button(tr("vote_value",tr(c.unanimous() ? "unanimous" : "majority")),
                () -> update.accept(tag -> tag.putBoolean("unanimous",!c.unanimous()))).icon(Items.COMPARATOR));
        buttons.add(AdventureMenu.back(back));
        var length = c.mode().equals("endless") ? label("endless") : tr("stages", c.stages());
        dialogs.openSetup(p,tr("settings"), length, buttons, Component.empty());
    }

    static void rules(EndlessWorld world, AdventureDialogs dialogs, ServerPlayer p, Runnable back) {
        requireLeader(world,p);
        var selected = settings(p).rules();
        var buttons = new ArrayList<Button>();
        for (String key : Campaign.RULES) buttons.add(new Button(selected.contains(key) ? tr("selected",label(key)) : label(key),() -> {
            edit(world,p,tag -> tag.putBoolean(key,!selected.contains(key)));
            rules(world,dialogs,p,back);
        }));
        buttons.add(new Button(tr("done"),back).back());
        dialogs.openSetup(p,tr("rules"),Component.empty(),buttons,Component.empty());
    }

    private static void choices(AdventureDialogs dialogs, ServerPlayer p, String title, List<String> values,
            String selected, int page, Consumer<String> choose, Runnable back) {
        var buttons = new ArrayList<Button>();
        values.stream().skip(page*8L).limit(8).forEach(k -> buttons.add(new Button(k.equals(selected) ? tr("selected",label(k)) : label(k),
                () -> { if (k.equals(selected)) back.run(); else choose.accept(k); })));
        AdventureDialogs.paginate(buttons, page, Math.ceilDiv(values.size(), 8), n -> choices(dialogs, p, title, values, selected, n, choose, back));
        buttons.add(AdventureMenu.back(back));
        dialogs.openSetup(p,tr(title),Component.empty(),buttons,Component.empty());
    }

    private static void requireLeader(EndlessWorld world, ServerPlayer p) {
        world.requireCity(p);
        if (world.lobby.joined(p.getUUID()) && !world.lobby.isLeader(p.getUUID())) throw new IllegalStateException("需要担任队长");
    }

    private static void edit(EndlessWorld world, ServerPlayer p, Consumer<CompoundTag> edit) {
        requireLeader(world,p);
        var persistent = p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        var data = persistent.getCompoundOrEmpty(KEY);
        edit.accept(data);
        persistent.put(KEY,data);
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,persistent);
        if (world.lobby.joined(p.getUUID())) world.lobby.members(p.getUUID()).forEach(world.lobby::unready);
    }
}
