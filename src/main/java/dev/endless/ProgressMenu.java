package dev.endless;

import dev.endless.player.Emeralds;
import dev.endless.player.ExpeditionKit;
import dev.endless.player.ExpeditionReport;
import dev.endless.player.Research;
import dev.endless.player.RunRelics;
import dev.endless.player.Talents;
import dev.endless.run.RunStore;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import dev.endless.ui.Codex;
import dev.endless.ui.MenuNetwork;
import dev.endless.ui.UiText;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.endless.AdventureMenu.back;
import static dev.endless.ui.UiText.tr;

final class ProgressMenu {
    private ProgressMenu() {}
    static void open(ServerPlayer p, RunStore store, AdventureDialogs ui) { research(p,store,ui,0); }

    private static ItemStack researchIcon(ServerPlayer player, Research.Entry entry, boolean missingBlueprint) {
        if (missingBlueprint && entry.blueprintItem().isPresent()) return entry.blueprintItem().get().getDefaultInstance();
        if (entry.kind().equals("relic")) return RunRelics.catalog(player).stream()
                .filter(relic -> relic.id().equals(entry.target())).findFirst()
                .map(RunRelics.Relic::iconStack).orElseGet(Items.BOOK::getDefaultInstance);
        return (switch (entry.kind()) {
            case "item" -> BuiltInRegistries.ITEM.getOptional(entry.target()).orElse(Items.SMITHING_TABLE);
            case "kit" -> Items.CHEST; case "talent" -> Items.EXPERIENCE_BOTTLE;
            case "event" -> Items.MAP; case "quest" -> Items.WRITABLE_BOOK; default -> Items.AMETHYST_CLUSTER;
        }).getDefaultInstance();
    }

    private static void research(ServerPlayer p, RunStore store, AdventureDialogs ui, int page) {
        Talents.requireCamp(p,store);
        var items = List.copyOf(Research.entries(p).entrySet());
        var buttons = new ArrayList<Button>();
        Runnable reopen = () -> research(p,store,ui,page);
        for (var e : items.stream().skip(page*6L).limit(6).toList()) {
            var id = e.getKey();
            var entry = e.getValue();
            var name = UiText.catalog("research",id,"",entry.name());
            boolean unlocked = Research.researched(p,id);
            boolean missing = entry.blueprint() && !Research.hasBlueprint(p,id);
            var status = unlocked ? tr("unlocked") : missing ? tr("blueprint_missing") : tr("emerald_price",entry.price());
            var icon = researchIcon(p,entry,missing);
            buttons.add(new Button(name,() -> {
                var actions = new ArrayList<Button>();
                if (!unlocked && !missing && Emeralds.balance(p,store)>=entry.price())
                    actions.add(new Button(tr("unlock"),() -> { Research.buy(p,store,id,entry); reopen.run(); }));
                actions.add(back(reopen));
                ui.openWithBody(p,name,List.of(new AdventureDialogs.Line(icon,status)),actions);
            }).icon(icon,status));
        }
        AdventureDialogs.paginate(buttons, page, Math.ceilDiv(items.size(), 6), n -> research(p, store, ui, n));
        buttons.add(new Button(tr("collection"),() -> collection(p,store,ui,0,reopen)).icon(Items.ENDER_CHEST));
        buttons.add(back(() -> MenuNetwork.open(p)));
        ui.open(p,tr("research"),tr("emerald_balance",Emeralds.balance(p,store)),buttons);
    }

    private static void collection(ServerPlayer p,RunStore store,AdventureDialogs ui,int page,Runnable parent) {
        var account = Research.account(p);
        var catalog = account.getCompoundOrEmpty("collection");
        var ids = catalog.keySet().stream().sorted().toList();
        var buttons = new ArrayList<Button>();
        for (String id : ids.stream().skip(page*6L).limit(6).toList()) {
            var record = account.getCompoundOrEmpty("souvenirs").getCompoundOrEmpty(id);
            int n = record.getIntOr("quantity", 0);
            var stack = dev.endless.player.SavedStacks.read(p,record.getCompoundOrEmpty("item"));
            var name = stack.isEmpty() ? UiText.literal(catalog.getStringOr(id, "")) : stack.getHoverName();
            var count = tr("quantity",n);
            Runnable reopen = () -> collection(p,store,ui,page,parent);
            buttons.add(new Button(name,() -> {
                var actions = new ArrayList<Button>();
                if (n>0) actions.add(new Button(tr("withdraw"),() -> { Research.withdraw(p,store,id); reopen.run(); }));
                actions.add(back(reopen));
                ui.openWithBody(p,name,List.of(new AdventureDialogs.Line(stack,count)),actions);
            }).icon(stack.isEmpty() ? Items.PAPER.getDefaultInstance() : stack,count));
        }
        AdventureDialogs.paginate(buttons, page, Math.ceilDiv(ids.size(), 6), n -> collection(p, store, ui, n, parent));
        buttons.add(back(parent));
        ui.open(p,tr("collection"),ids.isEmpty() ? tr("empty_list") : Component.empty(),buttons);
    }

    static void quests(ServerPlayer p,RunStore store,AdventureDialogs ui) { quests(p,store,ui,0); }
    private static void quests(ServerPlayer p,RunStore store,AdventureDialogs ui,int page) {
        Talents.requireCamp(p,store);
        var job = Research.account(p).getCompoundOrEmpty("job");
        var buttons = new ArrayList<Button>();
        Component body = Component.empty();
        if (!job.isEmpty()) {
            var id = Identifier.tryParse(job.getStringOr("id", ""));
            var name = id == null ? UiText.literal(job.getStringOr("name", "")) : UiText.catalog("commissions",id,"",job.getStringOr("name", ""));
            body=tr("job_progress",name,job.getIntOr("done", 0),job.getIntOr("goal", 0),job.getIntOr("pay", 0));
            if (job.getIntOr("done", 0)>=job.getIntOr("goal", 0)) buttons.add(new Button(tr("collect_pay"),() -> {
                Research.redeemJob(p,store); quests(p,store,ui);
            }));
            buttons.add(new Button(tr("abandon_job"),() -> {
                Talents.requireCamp(p,store); Research.account(p).remove("job"); ExpeditionKit.savePlayer(p); quests(p,store,ui);
            }));
        } else {
            var entries = Research.jobs(p).entrySet().stream().filter(e -> Research.allowed(p,"quest",e.getKey())).toList();
            for (var e : entries.stream().skip(page*6L).limit(6).toList()) {
                var j = e.getValue();
                var name = UiText.catalog("commissions",e.getKey(),"",j.name());
                var detail = tr("job_offer",j.goal(),j.emeralds());
                Item icon = switch (j.metric()) {
                    case "kills" -> Items.IRON_SWORD; case "bosses" -> Items.WITHER_SKELETON_SKULL;
                    case "rooms" -> Items.COMPASS; default -> Items.AMETHYST_SHARD;
                };
                buttons.add(new Button(name,() -> ui.open(p,name,detail,List.of(
                        new Button(tr("take_job"),() -> { Research.accept(p,store,e.getKey()); quests(p,store,ui); }),
                        back(() -> quests(p,store,ui,page))))).icon(icon,detail));
            }
            AdventureDialogs.paginate(buttons, page, Math.ceilDiv(entries.size(), 6), n -> quests(p, store, ui, n));
        }
        buttons.add(back(() -> MenuNetwork.open(p)));
        ui.open(p,tr("camp_jobs"),body,buttons);
    }

    private record ReportTab(String id, Item icon) {}
    private static final List<ReportTab> TABS = List.of(new ReportTab("breakdown",Items.EMERALD),
            new ReportTab("gear",Items.IRON_CHESTPLATE),new ReportTab("kept",Items.ECHO_SHARD),
            new ReportTab("discoveries",Items.BOOK),new ReportTab("achievements",Items.GOLD_INGOT));

    static void last(ServerPlayer p,AdventureDialogs ui,Runnable parent) {
        var report = Research.account(p).getCompoundOrEmpty("report");
        if (report.isEmpty()) {
            ui.open(p,tr("report"),tr("no_record"),parent == AdventureMenu.CLOSE ? List.of() : List.of(back(parent)));
            return;
        }
        var buttons = new ArrayList<Button>();
        Runnable reopen = () -> last(p,ui,parent);
        for (var tab : TABS) {
            var name = tr("report."+tab.id());
            var rows = report.getListOrEmpty(tab.id());
            buttons.add(new Button(name,() -> {
                var lines = rows.stream().map(row -> new AdventureDialogs.Line(
                        ExpeditionReport.displayLine(p,report,row.asString().orElse("")))).toList();
                ui.openWithBody(p,name,lines.isEmpty() ? List.of(new AdventureDialogs.Line(tr("empty_list"))) : lines,List.of(back(reopen)));
            }).icon(tab.icon()));
        }
        buttons.add(new Button(tr("codex"),() -> Codex.open(p,reopen)).icon(Items.WRITABLE_BOOK));
        if (parent != AdventureMenu.CLOSE) buttons.add(back(parent));
        long seconds = report.getLongOr("seconds", 0L);
        String time = String.format(java.util.Locale.ROOT,"%d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);
        String ending = report.getStringOr("ending", "");
        var title = ending.isEmpty() ? UiText.literal("冒险"+report.getStringOr("result", "")) : UiText.literal(ending);
        ui.open(p,title,tr("report_summary",report.getIntOr("stage", 0),time,report.getIntOr("kills", 0),
                report.getIntOr("bosses", 0),report.getIntOr("gold", 0),report.getLongOr("converted", 0L),report.getLongOr("converted", 0L)+report.getIntOr("gold", 0)),buttons);
    }
}
