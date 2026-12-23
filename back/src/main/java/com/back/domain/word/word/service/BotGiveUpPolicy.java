package com.back.domain.word.word.service;

import com.back.domain.game.game.entity.GameDifficulty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 봇이 낼 단어가 있어도 이번 턴을 포기할지 정하는 클래스. (WORD-131)
 * 사전에는 사용 빈도가 없어서 단어만 쉽게 골라서는 봇이 거의 막히지 않는다. 그래서 쉬움 봇은 가끔 단어를 못 떠올린 것처럼 진다.
 * <p>
 * BotWordSelector에서 떼어 둔 이유: 확률을 0과 1로 고정하면 스프링과 DB 없이도 결과가 늘 같은 테스트를 할 수 있다.
 */
@Component
public class BotGiveUpPolicy {
    // 봇이 이만큼 내기 전에는 포기하지 않는다. 시작하자마자 이기면 허무하기 때문이다.
    // 낼 단어가 있는데 일부러 포기할 때만 적용한다. 낼 단어가 없으면 그 전에도 진다. (BotWordSelector)
    static final int MIN_BOT_WORDS = 3;

    private final double easyGiveUpProbability;

    /**
     * @param easyGiveUpProbability 쉬움 봇이 한 턴에 포기할 확률. 0(포기하지 않음)부터 1(항상 포기)까지
     * @throws IllegalArgumentException 확률이 0~1을 벗어나면
     */
    public BotGiveUpPolicy(@Value("${custom.bot.easyGiveUpProbability}") double easyGiveUpProbability) {
        // 10%를 10으로 잘못 적으면 봇이 항상 포기한다. 조용히 넘어가지 않게 서버를 띄울 때 막는다.
        // NaN은 어떤 비교도 false라서, "벗어나면"이 아니라 "안에 들지 않으면"으로 검사해야 걸린다.
        if (!(easyGiveUpProbability >= 0 && easyGiveUpProbability <= 1)) {
            throw new IllegalArgumentException("custom.bot.easyGiveUpProbability는 0 이상 1 이하여야 합니다.");
        }

        this.easyGiveUpProbability = easyGiveUpProbability;
    }

    /**
     * 이번 턴에 봇이 포기할지 정한다. 확률로 정하므로 부를 때마다 결과가 다를 수 있다.
     *
     * @param difficulty   대전 난이도. 난이도가 생기기 전에 만든 대전은 null이고, 이때는 포기하지 않는다.
     * @param botWordCount 봇이 이 대전에서 지금까지 낸 단어 수
     */
    public boolean shouldGiveUp(GameDifficulty difficulty, int botWordCount) {
        return difficulty == GameDifficulty.EASY
                && botWordCount >= MIN_BOT_WORDS
                // nextDouble은 0 이상 1 미만이라, 확률이 0이면 항상 false이고 1이면 항상 true다.
                && ThreadLocalRandom.current().nextDouble() < easyGiveUpProbability;
    }
}
