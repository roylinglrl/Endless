package dev.endless.world;

import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.endless.ModAdmin;
import dev.endless.player.RunRelics;
import dev.endless.player.StudioVisit;
import dev.endless.ui.AdventureDialogs;
import dev.endless.ui.AdventureDialogs.Button;
import dev.endless.ui.UiText;
import java.io.IOException;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid="endless")
public final class BuildingStudio {
    public static final ResourceKey<Level> DIMENSION=ResourceKey.create(Registries.DIMENSION,Identifier.parse("endless:template_studio"));
    private static final Map<ResourceManager,StudioPlots> STUDIOS=new WeakHashMap<>();
    private static final int PAGE=8;

    public static boolean inside(ServerPlayer player) { return player.level().dimension()==DIMENSION; }
    private static Component label(String suffix,Object... values) {
        return Component.translatable("endless.admin.studio"+suffix,values);
    }
    private static void allowed(ServerPlayer p) {
        if(!ModAdmin.enabled(p)) throw new UiText.Failure("admin_disabled");
        if(RunRelics.run(p)!=null) throw new UiText.Failure("lab_active_run");
    }
    private static StudioPlots studio(ServerLevel level) {
        return STUDIOS.computeIfAbsent(level.getServer().getResourceManager(),manager->{
            try { return new StudioPlots(level); }
            catch(IOException | RuntimeException e) { throw failure("catalog",e); }
        });
    }
    private static IllegalStateException failure(String name,Exception e) {
        com.mojang.logging.LogUtils.getLogger().error("Building studio: {}",name,e);
        return new UiText.Failure("studio_template",name,e.getMessage()==null?"":e.getMessage());
    }

    public static void enter(ServerPlayer player) {
        allowed(player);
        if(inside(player)) return;
        var level=player.level().getServer().getLevel(DIMENSION);
        if(level==null) throw new UiText.Failure("lab_unavailable");
        var plot=studio(level).plots.values().iterator().next();
        try { plot.build(level,false); }
        catch(IOException e) { throw failure(plot.entry().name(),e); }
        if(RoomLab.inside(player)) RoomLab.leave(player);
        StudioVisit.start(player);
        try {
            RoomLab.teleport(player,level,plot.viewpoint(),180,24);
            fly(player);
        } catch(RuntimeException ex) {
            if(inside(player)) leave(player);
            else StudioVisit.restore(player);
            throw ex;
        }
    }

    private static void fly(ServerPlayer p) {
        p.setGameMode(GameType.CREATIVE);
        if(!p.isCreative()) throw new UiText.Failure("admin_permission");
        p.getAbilities().flying=true;
        p.onUpdateAbilities();
    }

    public static void leave(ServerPlayer player) {
        if(inside(player)) {
            var visit=StudioVisit.visit(player);
            var dest=visit.read("dimension",Level.RESOURCE_KEY_CODEC).map(player.level().getServer()::getLevel);
            var pos=visit.read("position",Vec3.CODEC);
            if(dest.isPresent() && dest.get().dimension()!=DIMENSION && pos.isPresent())
                RoomLab.teleport(player,dest.get(),pos.get(),visit.getFloatOr("yaw",0),visit.getFloatOr("pitch",0));
            else Hub.camp(player);
        }
        StudioVisit.restore(player);
    }

    private static StudioPlots current(ServerPlayer p) {
        allowed(p);
        if(!inside(p) || StudioVisit.visit(p).isEmpty()) throw new UiText.Failure("studio_plot");
        return studio(p.level());
    }
    private static StudioPlots.Plot selected(ServerPlayer p,String expected) {
        var plot=current(p).near(p.blockPosition());
        if(plot==null || expected!=null && !expected.equals(plot.entry().name())) throw new UiText.Failure("studio_plot");
        return plot;
    }
    static void jump(ServerPlayer p,String key) {
        var plots=current(p).plots;
        var plot=plots.get(key);
        if(plot==null) plot=plots.values().stream().filter(t->key.equals(Integer.toString(t.number())) ||
                key.equals("%03d".formatted(t.number()))).findFirst().orElseThrow(()->new UiText.Failure("studio_plot"));
        try { plot.build(p.level(),false); }
        catch(IOException e) { throw failure(key,e); }
        fly(p);
        RoomLab.teleport(p,p.level(),plot.viewpoint(),180,24);
    }
    static void save(ServerPlayer p,String name) {
        var plot=selected(p,name);
        try { plot.save(p.level()); }
        catch(UiText.Failure ex) { throw ex; }
        catch(IOException | RuntimeException ex) { throw failure(plot.entry().name(),ex); }
        p.sendSystemMessage(label("_saved",plot.entry().name()+".schem"));
    }
    private static void reset(ServerPlayer p,String name) {
        var plot=selected(p,name);
        try { plot.build(p.level(),true); }
        catch(IOException ex) { throw failure(name,ex); }
        jump(p,name);
    }

    public static void menu(ServerPlayer p,AdventureDialogs dialogs) {
        var plots=current(p);
        var plot=plots.near(p.blockPosition());
        var buttons=new ArrayList<Button>();
        if(plot!=null && plot.built(p.level())) {
            String name=plot.entry().name();
            buttons.add(new Button(label("_save"),()->save(p,name)).icon(Items.WRITABLE_BOOK).primary());
            buttons.add(new Button(label("_reset"),()->dialogs.open(p,label("_reset"),Component.literal(name),List.of(
                    new Button(Component.translatable("gui.confirm"),()->reset(p,name)),
                    new Button(Component.translatable("gui.cancel"),()->menu(p,dialogs)).back()))).icon(Items.WATER_BUCKET));
        }
        for(var theme:TemplateFiles.THEMES) {
            var icon=switch(theme) {
                case "snow_mirror" -> Items.SPRUCE_SAPLING;
                case "deep_mine" -> Items.MINECART;
                case "cursed_forest" -> Items.SOUL_LANTERN;
                default -> Items.OAK_SAPLING;
            };
            buttons.add(new Button(UiText.stageTheme(theme),()->browse(p,dialogs,theme,0)).icon(icon));
        }
        buttons.add(new Button(Component.translatable("endless.admin.room_exit"),()->leave(p)).icon(Items.OAK_DOOR));
        dialogs.openSetup(p,label(""),plot==null?Component.empty():plot.title().copy().append("  ·  "+plot.entry().file()),buttons,Component.empty());
    }
    private static void browse(ServerPlayer p,AdventureDialogs dialogs,String theme,int page) {
        var list=current(p).plots.values().stream().filter(t->theme.equals(t.entry().theme())).toList();
        var buttons=new ArrayList<Button>();
        for(var plot:list.stream().skip((long)page*PAGE).limit(PAGE).toList())
            buttons.add(new Button(plot.title(),()->jump(p,plot.entry().name())));
        AdventureDialogs.paginate(buttons,page,Math.ceilDiv(list.size(),PAGE),n->browse(p,dialogs,theme,n));
        buttons.add(new Button(Component.translatable("gui.back"),()->menu(p,dialogs)).back());
        dialogs.openSetup(p,UiText.stageTheme(theme),Component.empty(),buttons,Component.empty());
    }

    private static int run(CommandSourceStack source,String action,String name) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p=source.getPlayerOrException();
        try {
            switch(action) {
                case "enter" -> enter(p);
                case "exit" -> { if(!inside(p)) throw new UiText.Failure("studio_plot"); leave(p); }
                case "save" -> save(p,null);
                case "goto" -> jump(p,name);
                default -> throw new IllegalArgumentException(action);
            }
            return 1;
        } catch(IllegalStateException ex) { source.sendFailure(UiText.message(ex)); return 0; }
    }
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        ServerOnlyCustomSuggestion names=(server,context,builder)->{
            if(context.getSource() instanceof CommandSourceStack source && source.getEntity() instanceof ServerPlayer p
                    && inside(p) && ModAdmin.enabled(p)) {
                for(String key:current(p).plots.keySet()) if(key.contains(builder.getRemainingLowerCase())) builder.suggest(key);
            }
            return builder.buildFuture();
        };
        return Commands.literal("studio").executes(c->run(c.getSource(),"enter",""))
                .then(Commands.literal("save").executes(c->run(c.getSource(),"save","")))
                .then(Commands.literal("exit").executes(c->run(c.getSource(),"exit","")))
                .then(Commands.literal("goto").then(Commands.argument("template",StringArgument.greedyString())
                        .suggests(names.toBrigadier()).executes(c->run(c.getSource(),"goto",StringArgument.getString(c,"template")))));
    }

    @SubscribeEvent public static void protectFloor(net.neoforged.neoforge.event.level.block.BreakBlockEvent e) {
        if(e.getPlayer() instanceof ServerPlayer player && inside(player)) {
            var pos=e.getPos();
            var plot=studio(player.level()).near(pos);
            if(pos.getY()<64 || plot!=null && plot.isLabel(pos)) e.setCanceled(true);
        }
    }

    @SubscribeEvent public static void build(LevelTickEvent.Post e) {
        if(e.getLevel() instanceof ServerLevel level && level.dimension()==DIMENSION && !level.players().isEmpty()) {
            try { studio(level).tick(level); }
            catch(IllegalStateException ex) {
                for(var p:List.copyOf(level.players())) {p.sendSystemMessage(UiText.message(ex));leave(p);}
            }
        }
    }
    @SubscribeEvent public static void changed(PlayerEvent.PlayerChangedDimensionEvent e) {
        if(e.getEntity() instanceof ServerPlayer p && e.getFrom()==DIMENSION && !inside(p)) StudioVisit.restore(p);
    }
    @SubscribeEvent public static void visitor(PlayerTickEvent.Post e) {
        if(!(e.getEntity() instanceof ServerPlayer p) || p.tickCount%10!=0) return;
        if(inside(p)) {
            if(!ModAdmin.enabled(p) || StudioVisit.visit(p).isEmpty()) leave(p);
        } else if(!StudioVisit.visit(p).isEmpty()) StudioVisit.restore(p);
    }
}
