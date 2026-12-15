package dev.endless.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.endless.run.RunStore;
import dev.endless.ui.Codex;
import dev.endless.ui.UiText;
import dev.endless.world.Arena;
import dev.endless.world.GemBenchMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = "endless")
public final class ExpeditionReport {
    private record Rates(int cap, List<Integer> base, Map<String,Integer> factors, int supply, int relic) {
        static final Rates DEFAULT = new Rates(720,List.of(2,4,7,11,16,22,28,35,42,50),
                Map.of("common",1,"fine",2,"rare",4,"epic",8,"unique",20),8,8);
        static final Codec<Rates> CODEC = RecordCodecBuilder.create(i -> i.group(
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("cap").forGetter(Rates::cap),
                ExtraCodecs.NON_NEGATIVE_INT.listOf(10,10).fieldOf("tier_values").forGetter(Rates::base),
                Codec.unboundedMap(Codec.STRING,ExtraCodecs.POSITIVE_INT).fieldOf("quality_multipliers").forGetter(Rates::factors),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("supplies_per_emerald").forGetter(Rates::supply),
                ExtraCodecs.NON_NEGATIVE_INT.fieldOf("relic_value").forGetter(Rates::relic)).apply(i,Rates::new));
    }
    private static final Identifier STANDARD = Identifier.fromNamespaceAndPath("endless","standard");
    private static final DataCatalog<Rates,Map<Identifier,Rates>> RATES = new DataCatalog<>("settlement",Rates.CODEC,Map::copyOf);
    @SubscribeEvent public static void reload(AddServerReloadListenersEvent event) { RATES.register(event); }

    public static void begin(ServerPlayer p) {
        var run = RunRelics.run(p);
        var journal = Research.section(ExpeditionKit.backup(p),"journey");
        if (run != null) journal.putInt("slot",run.slot());
        var known = new CompoundTag();
        Codex.discoveries(p).forEach((id,name) -> known.putBoolean(id,true));
        journal.put("known",known);
    }

    public static void recordItem(ServerPlayer p, ItemStack stack) {
        if (ExpeditionKit.hasKit(p) && (RolledGear.isRolled(stack) || ArsenalItems.isCharm(stack))) {
            var journal = Research.section(ExpeditionKit.backup(p),"journey");
            var name = stack.getHoverName();
            String key = itemKey(stack,name);
            Research.section(journal,"gear").putBoolean(key,true);
            saveLabel(p,Research.section(journal,"labels"),key,name);
        }
    }

    // Two qualities of the same item have the same visible name but distinct report rows.
    private static String itemKey(ItemStack stack, Component name) {
        return RolledGear.isRolled(stack) ? "endless:gear/" + RolledGear.quality(stack) + "/" + name.getString() : name.getString();
    }

    private static void saveLabel(ServerPlayer p, CompoundTag labels, String text, Component component) {
        labels.putString(text,net.minecraft.network.chat.ComponentSerialization.CODEC.encodeStart(p.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE),component).getOrThrow().toString());
    }

    private static Component readLabel(ServerPlayer p, CompoundTag labels, String text) {
        if (labels.getString(text).isPresent()) {
            try {
                var label = net.minecraft.network.chat.ComponentSerialization.CODEC.parse(p.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE),com.google.gson.JsonParser.parseString(labels.getStringOr(text, ""))).result().orElse(null);
                if (label != null) return label;
            } catch (com.google.gson.JsonParseException ignored) {}
        }
        return UiText.literal(text);
    }

    public static Component displayLine(ServerPlayer p, CompoundTag report, String text) {
        return readLabel(p,report.getCompoundOrEmpty("labels"),text);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 20 != 0 || !p.level().dimension().equals(Arena.DIMENSION)) return;
        var run = RunRelics.run(p);
        if (run == null || !ExpeditionKit.hasKit(p)) return;
        var journal = Research.section(ExpeditionKit.backup(p),"journey");
        journal.putLong("seconds",journal.getLongOr("seconds", 0L)+1);
        journal.putDouble("conversion", Talents.conversionBonus(p));
        countCompletedRooms(p, journal, run.completedRooms());
    }

    private static void countCompletedRooms(ServerPlayer player, CompoundTag journal, int completed) {
        int recorded = journal.getIntOr("rooms", 0);
        if (completed > recorded) {
            Research.progress(player,"rooms",completed-recorded);
            journal.putInt("rooms",completed);
        }
    }

    @SubscribeEvent public static void killed(LivingDropsEvent e) {
        if (!(e.getSource().getEntity() instanceof ServerPlayer p) || !ExpeditionKit.hasKit(p) ||
                !p.level().dimension().equals(Arena.DIMENSION)) return;
        var mob = e.getEntity().getPersistentData();
        var run = RunRelics.run(p);
        if (run == null || !mob.contains("endless.enemy") || mob.getIntOr("endless.slot", 0) != run.slot()) return;
        var journal = Research.section(ExpeditionKit.backup(p),"journey");
        journal.putInt("kills",journal.getIntOr("kills", 0)+1);
        Research.progress(p,"kills",1);
        if (mob.getBooleanOr("endless.boss", false) || !run.campaignRun() && mob.getIntOr("endless.enemy", 0)==0) {
            journal.putInt("bosses",journal.getIntOr("bosses", 0)+1);
            Research.progress(p,"bosses",1);
        }
    }

    private static void line(ListTag rows, String value) { rows.add(StringTag.valueOf(value)); }
    private static void achievement(ServerPlayer p, String key, String name, boolean achieved, ListTag lines) {
        if (!achieved) return;
        var unlocked = Research.section(Research.account(p),"achievements");
        if (unlocked.getBooleanOr(key, false)) return;
        unlocked.putBoolean(key,true);
        var advancement = p.level().getServer().getAdvancements().get(Identifier.fromNamespaceAndPath("endless",key));
        if (advancement != null) p.getAdvancements().award(advancement,"earned");
        line(lines,name);
    }

    /** Runs before the expedition inventory is restored, also on login after the rest of a party finishes. */
    public static void settle(ServerPlayer p, RunStore store) {
        if (!ExpeditionKit.hasKit(p)) return;
        var receipt = store.lastReceipt(p.getUUID());
        if (receipt == null) return;
        var account = Research.account(p);
        var journal = ExpeditionKit.backup(p).getCompoundOrEmpty("journey");
        if (journal.contains("slot") && journal.getIntOr("slot", 0) != receipt.slot() ||
                account.getCompoundOrEmpty("report").getIntOr("slot", 0) == receipt.slot()) return;
        countCompletedRooms(p,journal,receipt.completedRooms());
        var report = new CompoundTag();
        report.putInt("slot",receipt.slot());
        report.putString("result",receipt.result());
        if (receipt.ending() != null && !receipt.ending().isEmpty()) report.putString("ending",receipt.ending());
        report.putInt("stage",receipt.stage()); report.putInt("depth",receipt.depth()+1);
        report.putLong("seconds",journal.getLongOr("seconds", 0L)); report.putInt("kills",journal.getIntOr("kills", 0));
        report.putInt("bosses",journal.getIntOr("bosses", 0));
        var rates = RATES.get(p).getOrDefault(STANDARD,Rates.DEFAULT);
        var items = new ArrayList<ItemStack>();
        var inv = p.getInventory();
        for (int slot=0; slot<inv.getContainerSize(); slot++) items.add(inv.getItem(slot));
        var grid = p.inventoryMenu.getCraftSlots();
        for (int slot=0; slot<grid.getContainerSize(); slot++) items.add(grid.getItem(slot));
        items.add(p.containerMenu.getCarried());
        // Only the equipment is held by the bench. The socket slots mirror its embedded gems.
        if (p.containerMenu instanceof GemBenchMenu bench) items.add(bench.gear());
        if (p.containerMenu instanceof dev.endless.world.ArcaneBenchMenu bench) items.add(bench.staff());
        var kept = new ListTag();
        var labels = journal.getCompoundOrEmpty("labels").copy();
        var breakdown = new java.util.LinkedHashMap<String,Long>();
        var supplies = new java.util.TreeMap<String,Long>();
        var gear = journal.getCompoundOrEmpty("gear");
        int coins = 0;
        for (int next = 0; next < items.size(); next++) {
            var stack = items.get(next);
            if (stack.isEmpty()) continue;
            if (stack.is(ArsenalItems.GOLD_COIN.get())) {
                coins += stack.getCount();
                continue;
            }
            // The container and its current contents have independent origins.
            var container = stack.get(DataComponents.CONTAINER);
            if (container != null) container.nonEmptyItems().forEach(item -> items.add(item.create()));
            var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
            if (bundle != null) bundle.items().forEach(item -> items.add(item.create()));
            var label = stack.getHoverName();
            String name = itemKey(stack,label);
            saveLabel(p,labels,name,label);
            if (!Research.tokenId(stack).isEmpty()) {
                Research.keep(p,stack);
                String counted = name+" ×"+stack.getCount();
                line(kept,counted);
                saveLabel(p,labels,counted,stack.getHoverName().copy().append(" ×"+stack.getCount()));
                Research.progress(p,"finds",stack.getCount());
                continue;
            }
            if (ExpeditionKit.isStartingItem(stack)) continue;
            if (RolledGear.isRolled(stack)) {
                int tier = Math.clamp(RolledGear.tier(stack),1,10);
                long value = (long)rates.base.get(tier-1) * rates.factors.getOrDefault(RolledGear.quality(stack),1);
                breakdown.merge(name, value*stack.getCount(),Long::sum);
                gear.putBoolean(name,true);
            } else if (ArsenalItems.isCharm(stack) || !RolledGear.codexGroup(p,stack).isEmpty()) {
                // Existing plain equipment and gear from older content packs may have no expedition roll.
                String quality = RolledGear.quality(stack);
                if (quality.isEmpty()) quality = ArsenalItems.isCharm(stack) ? "rare" : "common";
                long value = rates.base.get(0) * (long)rates.factors.getOrDefault(quality,1);
                breakdown.merge(name,value*stack.getCount(),Long::sum);
                gear.putBoolean(name,true);
            } else supplies.merge(name,(long)stack.getCount(),Long::sum);
        }
        // Receipt gold is the legacy remainder, already credited by RunStore.
        int coinValue = coins * DungeonCoins.VALUE;
        report.putInt("gold", receipt.gold() + coinValue);
        var heldRelics = RunRelics.owned(p);
        for (var relic : heldRelics) {
            if (!ExpeditionKit.backup(p).getBooleanOr("starter_relic." + relic.id(), false))
                breakdown.merge(relic.name(),(long)rates.relic,Long::sum);
        }
        long remainder = 0;
        for (var supply : supplies.entrySet()) {
            long count = supply.getValue();
            long units = remainder + count;
            breakdown.put(supply.getKey()+" ×"+count, rates.supply == 0 ? 0 : units/rates.supply);
            saveLabel(p,labels,supply.getKey()+" ×"+count,readLabel(p,labels,supply.getKey()).copy().append(" ×"+count));
            remainder = rates.supply == 0 ? 0 : units%rates.supply;
        }
        var lines = new ListTag();
        long raw = breakdown.values().stream().mapToLong(Long::longValue).sum();
        boolean progressed = receipt.depth()>0 || coins>0 || receipt.gold()>0 || journal.getIntOr("rooms", 0)>0 || journal.getIntOr("kills", 0)>0 || !kept.isEmpty();
        breakdown.forEach((name,value) -> {
            String suffix = "    "+(progressed ? value : 0);
            line(lines,name+suffix);
            saveLabel(p,labels,name+suffix,readLabel(p,labels,name).copy().append(suffix));
        });
        long bonus = Math.round(raw*Math.max(journal.getDoubleOr("conversion", 0.0),Talents.conversionBonus(p)));
        long amount = progressed ? Math.min(rates.cap,raw+bonus) : 0;
        if (progressed && bonus>0) {
            String text = "转化天赋    +"+bonus;
            line(lines,text);
            saveLabel(p,labels,text,UiText.tr("report_bonus",bonus));
        }
        if (progressed && raw+bonus>rates.cap) {
            String text = "物资转化上限    "+rates.cap;
            line(lines,text);
            saveLabel(p,labels,text,UiText.tr("report_cap",rates.cap));
        }
        report.putLong("converted",amount);
        report.put("breakdown",lines); report.put("kept",kept);
        var obtained = new ListTag();
        gear.keySet().stream().sorted().forEach(name -> line(obtained,name));
        heldRelics.forEach(relic -> line(obtained,relic.name()));
        report.put("gear",obtained);
        var discoveries = new ListTag();
        var old = journal.getCompoundOrEmpty("known");
        Codex.discoveries(p).forEach((id,name) -> { if (!old.contains(id)) line(discoveries,name); });
        report.put("discoveries",discoveries);
        var awards = new ListTag();
        achievement(p,"pathfinder","初探地牢",progressed,awards);
        achievement(p,"chronicler","档案收藏家",!kept.isEmpty(),awards);
        achievement(p,"boss_hunter","首领猎人",journal.getIntOr("bosses", 0)>0,awards);
        achievement(p,"victor","凯旋",receipt.result().equals("胜利"),awards);
        report.put("achievements",awards);
        report.put("labels",labels);
        account.put("report",report);
        Emeralds.credit(p,amount + coinValue);
        ExpeditionKit.savePlayer(p);
    }
    private ExpeditionReport() {}
}
