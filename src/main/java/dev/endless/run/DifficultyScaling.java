package dev.endless.run;

public final class DifficultyScaling {
    private DifficultyScaling() {}

    public static double healthBonus(int rank) { return .063 * rank; }
    public static double attackBonus(int rank) { return .04 * rank; }
    public static double coinBonus(int rank) { return .04 * rank; }
    public static double qualityWeightBonus(int rank) { return .015 * rank; }
    public static double restHealing(int rank) { return Math.max(.25, 1 - rank * .035); }

    public static int lifePenalty(int rank, boolean lifeContract) {
        return (rank < 2 ? 0 : 1 + (rank - 2) / 5) + (lifeContract ? 1 : 0);
    }

    public static int startingLives(int members, int penalty) {
        return Math.clamp(2L + members - penalty, 0, 10);
    }
}
