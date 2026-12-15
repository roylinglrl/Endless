package dev.endless;

import dev.endless.run.DifficultyScaling;
import java.math.BigDecimal;
import net.minecraft.network.chat.Component;
import static dev.endless.ui.UiText.tr;

final class DifficultyPreview {
    private DifficultyPreview() {}

    static Component tooltip(int rank, int partySize, boolean lifeContract) {
        var result = tr("difficulty.combat", percent(DifficultyScaling.healthBonus(rank)), percent(DifficultyScaling.attackBonus(rank)))
                .append("\n").append(tr("difficulty.reward", percent(DifficultyScaling.coinBonus(rank)), percent(DifficultyScaling.qualityWeightBonus(rank))))
                .append("\n").append(tr("difficulty.sustain", percent(DifficultyScaling.restHealing(rank)),
                        DifficultyScaling.startingLives(partySize, DifficultyScaling.lifePenalty(rank, lifeContract))));
        if (rank >= 3) result.append("\n").append(tr("difficulty.elite_promotion"));
        if (rank >= 7) result.append("\n").append(tr("difficulty.boss_echo"));
        if (rank >= 9) result.append("\n").append(tr("difficulty.elite_affix"));
        if (rank >= 15) result.append("\n").append(tr("difficulty.secret_boss"));
        return result;
    }

    private static String percent(double ratio) {
        return BigDecimal.valueOf(Math.round(ratio * 1000), 1).stripTrailingZeros().toPlainString() + "%";
    }
}
