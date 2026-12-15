package dev.endless;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.endless.player.GemSockets;
import dev.endless.player.RolledGear;
import dev.endless.player.RoomRewards;
import dev.endless.run.Campaign;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import dev.endless.ui.Codex;
import dev.endless.ui.UiText;
import dev.endless.world.DamageRangeStats;
import dev.endless.world.RoomLab;
import dev.endless.world.BuildingStudio;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = "endless")
public final class ModAdmin {
    private static final String FLAG = "endless:admin_mode";
    private static final List<String> QUALITIES = List.of("common", "fine", "rare", "epic", "unique");
    private static final List<String> QUALITY_ZH = List.of("普通", "精良", "稀有", "史诗", "独特");
    private static final int PAGE_SIZE = 8;

    private ModAdmin() {}

    static boolean authorized(ServerPlayer player) {
        return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
                || player.level().getServer().isSingleplayerOwner(player.nameAndId());
    }

    public static boolean enabled(ServerPlayer player) {
        return authorized(player) && player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getBooleanOr(FLAG,false);
    }

    private static void setEnabled(ServerPlayer player, boolean value) {
        if (!authorized(player)) throw new UiText.Failure("admin_permission");
        if (!value && BuildingStudio.inside(player)) BuildingStudio.leave(player);
        if (!value && RoomLab.inside(player)) RoomLab.leave(player);
        CompoundTag persisted = player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        if (value) persisted.putBoolean(FLAG,true);
        else persisted.remove(FLAG);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,persisted);
    }

    private static void requireEnabled(ServerPlayer player) {
        if (!enabled(player)) throw new UiText.Failure("admin_disabled");
    }

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        var tier = Commands.argument("tier", IntegerArgument.integer(0,10))
                .executes(c -> reloadHeld(c,IntegerArgument.getInteger(c,"tier"),"",null));
        for (int i = 0; i <= QUALITIES.size(); i++) {
            String quality = i == 0 ? "" : QUALITIES.get(i-1);
            var names = List.of(Integer.toString(i),i == 0 ? "random" : quality,i == 0 ? "随机" : QUALITY_ZH.get(i-1));
            for (String name : names) {
                var rarity = Commands.literal(name).executes(c -> reloadHeld(c,IntegerArgument.getInteger(c,"tier"),quality,null));
                for (int sockets = 0; sockets <= GemSockets.MAX_SOCKETS; sockets++) {
                    int count = sockets;
                    rarity.then(Commands.literal(Integer.toString(count))
                            .executes(c -> reloadHeld(c,IntegerArgument.getInteger(c,"tier"),quality,count)));
                }
                tier.then(rarity);
            }
        }
        var reload = Commands.literal("reload").executes(c -> reloadHeld(c,0,"",null)).then(tier);
        var admin = Commands.literal("admin")
                .then(BuildingStudio.command())
                .then(Commands.literal("forest").executes(c -> forest(c,null))
                        .then(Commands.literal("exit").executes(c -> exitPreview(c)))
                        .then(Commands.argument("seed",LongArgument.longArg())
                                .executes(c -> forest(c,LongArgument.getLong(c,"seed")))))
                .then(Commands.literal("on").executes(c -> toggleCommand(c,true)))
                .then(Commands.literal("off").executes(c -> toggleCommand(c,false)));
        event.getDispatcher().register(Commands.literal("endless").then(admin).then(Commands.literal("item").then(reload)));
    }

    private static int forest(CommandContext<CommandSourceStack> context, Long seed) throws CommandSyntaxException {
        var player=context.getSource().getPlayerOrException();
        try {
            RoomLab.forest(player,seed==null?player.getRandom().nextLong():seed);
            return 1;
        } catch (IllegalStateException problem) {
            context.getSource().sendFailure(UiText.message(problem));
            return 0;
        }
    }

    private static int exitPreview(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        try {
            if (!RoomLab.inside(player)) throw new UiText.Failure("lab_no_room");
            RoomLab.leave(player);
            return 1;
        } catch (IllegalStateException problem) {
            context.getSource().sendFailure(UiText.message(problem));
            return 0;
        }
    }

    private static int toggleCommand(CommandContext<CommandSourceStack> context, boolean value) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        if (!authorized(player)) {
            context.getSource().sendFailure(Component.translatable("endless.error.admin_permission"));
            return 0;
        }
        setEnabled(player,value);
        context.getSource().sendSuccess(() -> label(value ? "enabled" : "disabled"),false);
        return 1;
    }

    private static int reloadHeld(CommandContext<CommandSourceStack> context, int tier, String quality, Integer sockets) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        try {
            requireEnabled(player);
            var hand = player.getMainHandItem();
            if (hand.isEmpty()) throw new UiText.Failure("admin_empty_hand");
            var result = RolledGear.adminRerollHeld(player,hand,new SplittableRandom(player.getRandom().nextLong()),tier,quality,sockets);
            player.setItemInHand(InteractionHand.MAIN_HAND,result);
            player.inventoryMenu.broadcastChanges();
            context.getSource().sendSuccess(() -> Component.translatable("endless.admin.rerolled",result.getDisplayName(),
                    RolledGear.tier(result),Component.translatable("endless.gear.quality."+RolledGear.quality(result)),GemSockets.count(result)),false);
            return 1;
        } catch (IllegalStateException problem) {
            context.getSource().sendFailure(UiText.message(problem));
            return 0;
        }
    }

    static ItemStack giveRoll(ServerPlayer player, Item item, String quality) {
        requireEnabled(player);
        var template = item.getDefaultInstance();
        if (RolledGear.codexGroup(player,template).isEmpty()) throw new UiText.Failure("admin_unrollable");
        RoomRewards.requireSpace(player,template);
        var result = RolledGear.adminRoll(player,template,new SplittableRandom(player.getRandom().nextLong()),quality);
        if (!RolledGear.isRolled(result)) throw new UiText.Failure("admin_unrollable");
        if (!player.getInventory().add(result.copy())) throw new IllegalStateException("背包空间不足");
        player.inventoryMenu.broadcastChanges();
        return result;
    }

    static void open(ServerPlayer player, AdventureDialogs dialogs, EndlessWorld world, Runnable back) {
        if (!authorized(player)) throw new UiText.Failure("admin_permission");
        boolean on = enabled(player);
        Runnable reopen = () -> open(player,dialogs,world,back);
        var buttons = new ArrayList<Button>();
        if (on) {
            if (dev.endless.world.Hub.inCamp(player) && world.store.active(player.getUUID()) == null
                    && world.lobby.leaderOf(player.getUUID()).equals(player.getUUID()))
                buttons.add(new Button(label("single_stage"), () -> stageMenu(player,dialogs,world,0,reopen)).icon(Items.MAP));
            buttons.add(new Button(label("studio"), () -> BuildingStudio.enter(player)).icon(Items.JIGSAW));
            buttons.add(new Button(label("damage_range"), () -> RoomLab.enterDamageRange(player)).icon(Items.TARGET));
            buttons.add(new Button(label("generate"), () -> chooseItem(player,dialogs,0,reopen)).icon(Items.SMITHING_TABLE));
            buttons.add(new Button(UiText.tr("codex"), () -> Codex.open(player,reopen)).icon(Items.BOOK));
        }
        buttons.add(new Button(label(on ? "turn_off" : "turn_on"), () -> {
            setEnabled(player,!on);
            reopen.run();
        }).icon(Items.LEVER));
        buttons.add(AdventureMenu.back(back));
        dialogs.openSetup(player,label("title"),Component.empty(),buttons,Component.empty());
    }

    private static void stageMenu(ServerPlayer player, AdventureDialogs dialogs, EndlessWorld world, int page, Runnable back) {
        requireEnabled(player);
        var themes = Campaign.Opening.THEMES;
        var buttons = new ArrayList<Button>();
        for (var theme : themes.stream().skip((long)page * PAGE_SIZE).limit(PAGE_SIZE).toList()) {
            var icon = switch (theme) {
                case "forest" -> Items.OAK_SAPLING;
                case "snow_mirror" -> Items.SPRUCE_SAPLING;
                case "deep_mine" -> Items.MINECART;
                case "cursed_forest" -> Items.SOUL_LANTERN;
                default -> Items.MAP;
            };
            buttons.add(new Button(UiText.stageTheme(theme), () -> world.menus.singleStageHall(player,theme,
                    () -> stageMenu(player,dialogs,world,page,back))).icon(icon));
        }
        AdventureDialogs.paginate(buttons, page, Math.ceilDiv(themes.size(), PAGE_SIZE), n -> stageMenu(player, dialogs, world, n, back));
        buttons.add(AdventureMenu.back(back));
        dialogs.openSetup(player,label("single_stage"),Component.empty(),buttons,Component.empty());
    }

    static void damageRangeMenu(ServerPlayer player, AdventureDialogs dialogs) {
        requireEnabled(player);
        Runnable reopen = () -> damageRangeMenu(player,dialogs);
        dialogs.openSetup(player,label("damage_range"),DamageRangeStats.summary(player),List.of(
                new Button(label("reset_targets"), () -> RoomLab.resetDamageRange(player)).icon(Items.TARGET),
                new Button(label("generate"), () -> chooseItem(player,dialogs,0,reopen)).icon(Items.SMITHING_TABLE),
                new Button(label("room_exit"), () -> RoomLab.leave(player)).icon(Items.OAK_DOOR)),Component.empty());
    }

    static void previewMenu(ServerPlayer player, AdventureDialogs dialogs) {
        dialogs.open(player,UiText.stageTheme("forest"),Component.empty(),List.of(
                new Button(label("room_exit"), () -> RoomLab.leave(player)).icon(Items.OAK_DOOR)));
    }

    private static void chooseItem(ServerPlayer player, AdventureDialogs dialogs, int page, Runnable back) {
        requireEnabled(player);
        var items = BuiltInRegistries.ITEM.entrySet().stream()
                .filter(e -> e.getKey().identifier().getNamespace().equals("endless"))
                .filter(e -> !RolledGear.codexGroup(player,e.getValue().getDefaultInstance()).isEmpty())
                .sorted(Comparator.comparing(e -> e.getKey().identifier())).map(e -> e.getValue()).toList();
        var buttons = new ArrayList<Button>();
        Runnable reopen = () -> chooseItem(player,dialogs,page,back);
        var hand = player.getMainHandItem().getItem();
        if (page == 0 && !RolledGear.codexGroup(player,hand.getDefaultInstance()).isEmpty() && !items.contains(hand))
            buttons.add(itemButton(player,dialogs,hand,reopen));
        for (Item item : items.stream().skip((long)page*PAGE_SIZE).limit(PAGE_SIZE).toList())
            buttons.add(itemButton(player,dialogs,item,reopen));
        AdventureDialogs.paginate(buttons, page, Math.ceilDiv(items.size(), PAGE_SIZE), n -> chooseItem(player, dialogs, n, back));
        buttons.add(AdventureMenu.back(back));
        dialogs.open(player,label("generate"),Component.empty(),buttons);
    }

    private static Button itemButton(ServerPlayer player, AdventureDialogs dialogs, Item item, Runnable back) {
        return new Button(item.getDefaultInstance().getHoverName(), () -> generator(player,dialogs,item,"",ItemStack.EMPTY,back)).icon(item);
    }

    private static void generator(ServerPlayer player, AdventureDialogs dialogs, Item item, String quality, ItemStack last, Runnable back) {
        requireEnabled(player);
        var buttons = new ArrayList<Button>();
        var qualities = new ArrayList<String>();
        qualities.add("");
        qualities.addAll(QUALITIES);
        var selected = quality.isEmpty() ? label("random") : Component.translatable("endless.gear.quality."+quality);
        int next = (qualities.indexOf(quality)+1) % qualities.size();
        buttons.add(new Button(Component.translatable("endless.admin.quality",selected),
                () -> generator(player,dialogs,item,qualities.get(next),last,back)).icon(Items.AMETHYST_SHARD));
        buttons.add(new Button(label("roll_one"), () -> generator(player,dialogs,item,quality,giveRoll(player,item,quality),back))
                .icon(item));
        buttons.add(AdventureMenu.back(back));
        var lastRoll = last.isEmpty() ? List.<AdventureDialogs.Line>of()
                : List.of(new AdventureDialogs.Line(last,Component.translatable("endless.admin.generated",last.getHoverName())));
        dialogs.openSetup(player,item.getDefaultInstance().getHoverName(),lastRoll,buttons);
    }

    private static Component label(String suffix) { return Component.translatable("endless.admin."+suffix); }
}
