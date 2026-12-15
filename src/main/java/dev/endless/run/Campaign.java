package dev.endless.run;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** A snapshot of the leader's choices. Existing expeditions never change on a data reload. */
public record Campaign(String pace, int stages, int difficulty, String mode,
                       List<String> rules, String weaponFamily, boolean unanimous) {
    public static final int MAX_STAGES = 256;
    public static final List<String> PACES = List.of("quick", "normal", "long", "marathon");
    public static final List<String> MODES = List.of("standard", "endless", "random_challenge", "weapon", "boss_rush", "random_gear");
    public static final List<String> RULES = List.of("rebirth", "scarcity", "elites", "greed", "last_stand", "taboo", "darkness", "life_contract");
    public static final List<String> WEAPONS = List.of("sword", "dagger", "greatsword", "axe", "hammer", "spear", "bow", "crossbow", "firearm", "staff", "throwing");
    public static final Map<String,String> LABELS = Map.ofEntries(
            Map.entry("quick","快速"), Map.entry("normal","标准"), Map.entry("long","长程"), Map.entry("marathon","超长"),
            Map.entry("standard","经典冒险"), Map.entry("endless","无尽"), Map.entry("random_challenge","随机挑战"),
            Map.entry("weapon","武器挑战"), Map.entry("boss_rush","首领连战"), Map.entry("random_gear","随机装备"),
            Map.entry("rebirth","亡者复生"), Map.entry("scarcity","物资匮乏"), Map.entry("elites","精英敌人"),
            Map.entry("greed","贪婪商人"), Map.entry("last_stand","背水一战"), Map.entry("taboo","禁忌法术"),
            Map.entry("darkness","黑暗降临"), Map.entry("life_contract","生命契约"),
            Map.entry("sword","单手剑"), Map.entry("dagger","匕首"), Map.entry("greatsword","双手大剑"),
            Map.entry("axe","战斧"), Map.entry("hammer","战锤"), Map.entry("spear","长矛"), Map.entry("bow","弓"),
            Map.entry("crossbow","弩"), Map.entry("firearm","火器"), Map.entry("staff","法杖"), Map.entry("throwing","投掷武器"),
            Map.entry("forest","森林"), Map.entry("snow_mirror","雪境"), Map.entry("deep_mine","深层矿道"), Map.entry("cursed_forest","诅咒森林"));
    public enum Opening {
        FOREST("forest"), SNOW_MIRROR("snow_mirror"), DEEP_MINE("deep_mine"), CURSED_FOREST("cursed_forest");
        public static final List<String> THEMES = java.util.Arrays.stream(values()).map(o -> o.theme).toList();
        public final String theme;
        public final String label;
        Opening(String theme) { this.theme=theme; this.label=theme+"_open"; }
        public static Opening forTheme(String theme) {
            for (var opening : values()) if (opening.theme.equals(theme)) return opening;
            throw new IllegalArgumentException("Unknown map " + theme);
        }
    }

    public Campaign {
        rules = List.copyOf(new LinkedHashSet<>(rules));
        if (!PACES.contains(pace) || !MODES.contains(mode) || !WEAPONS.contains(weaponFamily) || !RULES.containsAll(rules)
                || stages < 1 || stages > MAX_STAGES || difficulty < 0 || difficulty > 21)
            throw new IllegalArgumentException("Invalid campaign settings");
    }
    public static String label(String key) { return LABELS.getOrDefault(key,key); }
    public static String difficultyLabel(int rank) {
        return switch (rank) {
            case 0 -> "简单"; case 1 -> "普通"; case 2 -> "困难"; case 21 -> "灾祸";
            default -> (rank < 9 ? "专家 " : rank < 15 ? "死亡 " : "炼狱 ") + (1 + (rank - 3) % 6);
        };
    }
    public Campaign resolve(long seed) {
        if (!mode.equals("random_challenge")) return this;
        var random = new SplittableRandom(seed ^ 0x92831a945bf21L);
        var pool = new ArrayList<>(RULES);
        var selected = new LinkedHashSet<>(rules);
        pool.removeAll(selected);
        int count = Math.min(pool.size(), 1 + random.nextInt(3));
        for (int i = 0; i < count; i++) selected.add(pool.remove(random.nextInt(pool.size())));
        return new Campaign(pace, stages, difficulty, mode, List.copyOf(selected), weaponFamily, unanimous);
    }
    public int lifePenalty() {
        return DifficultyScaling.lifePenalty(difficulty, rules.contains("life_contract"));
    }
}
