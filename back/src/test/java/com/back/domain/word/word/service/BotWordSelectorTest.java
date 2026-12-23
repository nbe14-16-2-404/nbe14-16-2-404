package com.back.domain.word.word.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameDifficulty;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;

/**
 * 봇이 규칙에 맞는 단어를 고르는지, 고를 단어가 없으면 대전을 끝내는지 확인한다.
 * 사전은 FakeDictionaryService를 쓴다. (사과 → 과자 → …, 수박 ↔ 박수, 개나리 → 리본·이름 등)
 * <p>
 * 봇은 후보 중에서 무작위로 고르므로, 후보가 여럿인 상황은 "어떤 단어인가"가 아니라 "후보 안에 드는가"로 검증한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional // 테스트가 끝나면 롤백해서 다른 테스트에 대전·턴이 남지 않게 한다
// 개발자 PC의 .env에 사전 API 키가 있어도 가짜 사전으로 검사하도록 값을 비운다.
// 봇이 세 단어를 낸 쉬움 대전에서는 항상 포기하게 한다. 그보다 짧은 대전을 쓰는 다른 테스트에는 영향이 없다.
@TestPropertySource(properties = {"custom.dictionary.apiKey=", "custom.bot.easyGiveUpProbability=1"})
public class BotWordSelectorTest {
    @Autowired
    private BotWordSelector botWordSelector;
    // 실제 빈(Fake 사전)을 감싼 스파이. 지정한 호출만 다른 값을 돌려주고, 나머지는 Fake 사전 그대로 동작한다.
    // Fake 사전에 없는 단어(한 글자 명사, 기호가 섞인 표제어)를 후보로 넣어 보려고 쓴다.
    @MockitoSpyBean
    private DictionaryService dictionaryService;
    @Autowired
    private GameService gameService;
    @Autowired
    private WordRepository wordRepository;

    /**
     * 테스트마다 새 게스트 대전을 만든다.
     */
    private Game newGame() {
        return gameService.startForGuest("guest-token-for-bot-test");
    }

    /**
     * 이미 낸 단어를 만든다: Word를 저장하고 그 단어로 턴을 하나 쌓는다.
     */
    private void addTurn(Game game, String code, String name, PlayerType playerType) {
        Word word = wordRepository.save(new Word(code, name, name + "의 뜻.", "명사"));
        gameService.addTurn(game, word, playerType);
    }

    /**
     * 단어 제출과 같은 순서로 봇 단어를 고른다: 마지막 단어의 끝 글자로 후보를 받고(fetchCandidates) → 그중에서 고른다.
     * 턴이 없는 대전이면 후보를 받을 글자가 없으므로 아무 글자로 받는다. (selectOrFinish가 IllegalStateException을 내는지 보는 테스트용)
     */
    private Optional<DictionaryEntry> select(Game game) {
        char lastChar = gameService.findLastTurn(game)
                .map(turn -> turn.getWord().getLastChar().charAt(0))
                .orElse('가');

        return botWordSelector.selectOrFinish(game, botWordSelector.fetchCandidates(lastChar));
    }

    @Test
    @DisplayName("마지막 단어의 끝 글자로 시작하는 단어를 고른다.")
    void t1() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        Optional<DictionaryEntry> picked = select(game);

        // Fake 사전에서 "과"로 시작하는 단어는 "과자"뿐이라 무작위여도 결과가 하나다.
        assertThat(picked).map(DictionaryEntry::name).contains("과자");
        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("이을 단어가 없으면 빈 Optional을 돌려주고 대전을 사용자 승리(NO_WORD)로 끝낸다.")
    void t2() {
        // 이 테스트는 Fake 사전에 "름"으로 시작하는 단어가 없다는 가정에 기댄다. (PR #36 리뷰 항목)
        // 누가 그런 단어를 추가하면 아래 검증이 아니라 여기서 먼저 깨져서 원인을 바로 알 수 있다.
        assertThat(dictionaryService.findNounsStartingWith('름')).isEmpty();

        Game game = newGame();
        addTurn(game, "T-1", "구름", PlayerType.USER);

        assertThat(select(game)).isEmpty();
        assertThat(game.isFinished()).isTrue();
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
    }

    @Test
    @DisplayName("두음법칙으로 허용되는 글자로 시작하는 단어도 후보에 넣는다.")
    void t3() {
        Game game = newGame();
        addTurn(game, "T-1", "개나리", PlayerType.USER);

        Optional<DictionaryEntry> picked = select(game);

        // "리" 뒤에는 "리본"(그대로)과 "이름"(리 → 이)이 모두 올 수 있다. 무작위라 둘 중 하나면 통과다.
        assertThat(picked).isPresent();
        assertThat(picked.get().name()).isIn("리본", "이름");
    }

    @Test
    @DisplayName("이번 대전에서 이미 쓴 단어는 고르지 않는다.")
    void t4() {
        Game game = newGame();
        addTurn(game, "T-1", "리본", PlayerType.USER);
        addTurn(game, "T-2", "본보기", PlayerType.BOT);
        addTurn(game, "T-3", "기차", PlayerType.USER);
        addTurn(game, "T-4", "차표", PlayerType.BOT);
        addTurn(game, "T-5", "개나리", PlayerType.USER);

        // 무작위로 고르므로 한 번만 불러서는 "리본"이 우연히 안 뽑힌 것과 구분되지 않는다.
        // 여러 번 불러도 "이름"만 나오는지 본다. (고르기만 하고 저장하지 않으므로 반복해도 상태가 같다)
        for (int i = 0; i < 20; i++) {
            assertThat(select(game)).map(DictionaryEntry::name).contains("이름");
        }
    }

    @Test
    @DisplayName("끝 글자로 시작하는 단어가 사전에 있어도 이미 썼으면 대전을 끝낸다.")
    void t5() {
        Game game = newGame();
        addTurn(game, "T-1", "수박", PlayerType.USER);
        addTurn(game, "T-2", "박수", PlayerType.BOT);
        // "수"로 시작하는 단어는 "수박"뿐인데 이미 썼다.

        assertThat(select(game)).isEmpty();
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
    }

    @Test
    @DisplayName("단어를 고르기만 하고 턴으로 저장하지는 않는다.")
    void t6() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        select(game);

        // 저장은 호출하는 쪽(단어 제출)의 책임이다. 여기서도 저장하면 턴이 두 번 쌓인다.
        assertThat(gameService.findTurns(game)).hasSize(1);
    }

    @Test
    @DisplayName("아직 턴이 없는 대전에서 부르면 IllegalStateException이 난다.")
    void t7() {
        Game game = newGame();

        // 사용자가 먼저 내는 규칙이라, 턴이 없는데 봇을 부른 것은 호출하는 코드의 실수다.
        assertThatThrownBy(() -> select(game))
                .isInstanceOf(IllegalStateException.class);
        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("한 글자 단어와 한글 음절이 아닌 글자가 섞인 단어는 고르지 않는다.")
    void t8() {
        // Fake 사전에는 이런 단어가 없어서, "과"로 시작하는 후보를 규칙에 어긋나는 것들로만 바꿔 끼운다.
        // 필터가 빠지면 이 중 하나가 뽑혀서 테스트가 깨진다.
        doReturn(List.of(
                new DictionaryEntry("X-1", "과", "한 글자 명사.", "명사"),
                new DictionaryEntry("X-2", "과-자", "기호가 섞인 표제어.", "명사")
        )).when(dictionaryService).findNounsStartingWith('과');

        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        // 낼 수 있는 후보가 하나도 없으므로 봇이 진다.
        assertThat(select(game)).isEmpty();
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
    }

    @Test
    @DisplayName("이미 끝난 대전에서 부르면 후보가 있어도 IllegalStateException이 난다.")
    void t9() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);
        gameService.surrender(game);

        // "과자"라는 후보가 있지만, 끝난 대전에서는 단어를 돌려주지 않는다.
        assertThatThrownBy(() -> select(game))
                .isInstanceOf(IllegalStateException.class);
        // 기권으로 끝난 결과가 봇 때문에 바뀌지 않는다.
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.SURRENDER);
    }

    /**
     * "과"로 시작하는 후보를 바꿔 끼우고, 주어진 난이도의 대전에서 봇이 여러 번 골랐을 때 나온 단어를 모은다.
     * 무작위로 고르므로 한 번이 아니라 여러 번 골라서 본다.
     */
    private Set<String> pickManyTimes(GameDifficulty difficulty, DictionaryEntry... candidates) {
        doReturn(List.of(candidates)).when(dictionaryService).findNounsStartingWith('과');

        Game game = gameService.startForGuest("guest-token-for-bot-test", null, difficulty);
        addTurn(game, "T-1", "사과", PlayerType.USER);

        Set<String> pickedNames = new HashSet<>();

        for (int i = 0; i < 50; i++) {
            pickedNames.add(select(game).orElseThrow().name());
        }

        return pickedNames;
    }

    private static final DictionaryEntry EASY_WORD = new DictionaryEntry("X-1", "과자", "쉬운 단어.", "명사", "일반어", "");
    private static final DictionaryEntry[] HARD_WORDS = {
            new DictionaryEntry("X-2", "과산화", "전문어.", "명사", "일반어", "화학"),
            new DictionaryEntry("X-3", "과줄", "방언.", "명사", "방언", ""),
            new DictionaryEntry("X-4", "과일나무", "네 글자 단어.", "명사", "일반어", ""),
            new DictionaryEntry("X-5", "과녁", "범주를 모르는 단어.", "명사"),
    };

    @Test
    @DisplayName("쉬움 난이도면 쉬운 단어(일반어, 전문어 아님, 3글자 이하)만 고른다.")
    void t10() {
        Set<String> pickedNames = pickManyTimes(
                GameDifficulty.EASY,
                EASY_WORD, HARD_WORDS[0], HARD_WORDS[1], HARD_WORDS[2], HARD_WORDS[3]
        );

        assertThat(pickedNames).containsExactly("과자");
    }

    @Test
    @DisplayName("쉬움 난이도에서 쉬운 단어가 없으면 다른 후보가 있어도 사용자 승리(NO_WORD)로 끝낸다.")
    void t11() {
        doReturn(List.of(HARD_WORDS)).when(dictionaryService).findNounsStartingWith('과');
        Game game = gameService.startForGuest("guest-token-for-bot-test", null, GameDifficulty.EASY);
        addTurn(game, "T-1", "사과", PlayerType.USER);

        // pickManyTimes는 봇이 지면 예외를 내므로, 지는 경우는 직접 한 번 골라서 본다.
        assertThat(select(game)).isEmpty();
        assertThat(game.isFinished()).isTrue();
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
    }

    @Test
    @DisplayName("어려움 난이도면 쉬운 단어로 좁히지 않는다.")
    void t12() {
        Set<String> pickedNames = pickManyTimes(GameDifficulty.HARD, EASY_WORD, HARD_WORDS[0]);

        // 50번을 골라 한쪽만 나올 확률은 2의 49제곱분의 1이라 사실상 없다.
        assertThat(pickedNames).containsExactlyInAnyOrder("과자", "과산화");
    }

    // 범주를 저장하기 전에 쌓인 단어. 범주를 몰라서 쉬운 단어로 치지는 않지만, 뜻풀이로 낯선 단어인지는 가릴 수 있다.
    private static final DictionaryEntry PERSON_NAME = new DictionaryEntry("X-6", "과문", "신라의 승려(?~?).", "명사");

    @Test
    @DisplayName("어려움 난이도면 쉬운 단어가 없어도 봇이 단어를 낸다.")
    void t15() {
        Set<String> pickedNames = pickManyTimes(GameDifficulty.HARD, HARD_WORDS);

        assertThat(pickedNames).isSubsetOf("과산화", "과줄", "과일나무", "과녁").isNotEmpty();
    }

    @Test
    @DisplayName("쉬움 난이도에서 일반어이고 짧아도 뜻풀이가 인명이면 고르지 않는다.")
    void t16() {
        DictionaryEntry personNameAsGeneral = new DictionaryEntry("X-8", "과문", "신라의 승려(?~?).", "명사", "일반어", "");

        Set<String> pickedNames = pickManyTimes(GameDifficulty.EASY, EASY_WORD, personNameAsGeneral);

        assertThat(pickedNames).containsExactly("과자");
    }

    @Test
    @DisplayName("쉬움 난이도에서 넘겨받은 후보가 어려운 단어뿐이어도, 그사이 DB에 저장된 쉬운 단어가 있으면 그 단어를 고른다.")
    void t17() {
        Game game = gameService.startForGuest("guest-token-for-bot-test", null, GameDifficulty.EASY);
        addTurn(game, "T-1", "사과", PlayerType.USER);
        // 범주가 "일반어"여야 쉬운 단어로 친다. 범주가 없는 생성자로 만들면 봇이 진다.
        wordRepository.save(new Word("X-9", "과일", "먹을 수 있는 열매.", "명사", "일반어", ""));

        Optional<DictionaryEntry> picked = botWordSelector.selectOrFinish(game, List.of(HARD_WORDS));

        // 난이도로 거르기 전에 후보가 비었는지 보면, DB를 다시 보지 않고 여기서 사용자 승리로 끝나 버린다.
        assertThat(picked).map(DictionaryEntry::name).contains("과일");
        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("어려움 난이도면 인명도 그대로 후보에 둔다.")
    void t18() {
        Set<String> pickedNames = pickManyTimes(GameDifficulty.HARD, EASY_WORD, PERSON_NAME);

        assertThat(pickedNames).containsExactlyInAnyOrder("과자", "과문");
    }

    @Test
    @DisplayName("넘겨받은 후보에 이을 수 없는 단어나 이미 쓴 단어가 섞여 있으면 다시 걸러 낸다.")
    void t13() {
        Game game = newGame();
        addTurn(game, "T-1", "수박", PlayerType.USER);
        addTurn(game, "T-2", "박수", PlayerType.BOT);

        // 마지막 단어가 "박수"라 "수"로 시작해야 한다. "박수"로 받은 후보("수박")는 이미 썼고, "기차"는 앞 글자가 맞지 않는다.
        // 후보를 받은 뒤 다른 요청이 먼저 턴을 쌓은 상황과 같다. 거르지 않으면 규칙에 어긋난 단어를 낸다.
        List<DictionaryEntry> staleCandidates = List.of(
                new DictionaryEntry("X-1", "수박", "이미 쓴 단어.", "명사"),
                new DictionaryEntry("X-2", "기차", "앞 글자가 다른 단어.", "명사")
        );

        assertThat(botWordSelector.selectOrFinish(game, staleCandidates)).isEmpty();
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
    }

    @Test
    @DisplayName("넘겨받은 후보로 이을 단어가 없어도, 그사이 DB에 저장된 단어가 있으면 대전을 끝내지 않고 그 단어를 고른다.")
    void t14() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);
        // 후보를 받은 뒤 잠그기 전에, 다른 대전이나 단어 검색이 "과"로 시작하는 단어를 저장한 상황이다.
        wordRepository.save(new Word("X-3", "과일", "사과, 배 따위의 먹을 수 있는 열매.", "명사"));

        // 넘겨받은 후보는 비어 있다. (잠그기 전에 받은 낡은 목록)
        Optional<DictionaryEntry> picked = botWordSelector.selectOrFinish(game, List.of());

        // DB를 다시 보지 않으면 여기서 사용자 승리로 끝나 버린다.
        assertThat(picked).map(DictionaryEntry::name).contains("과일");
        assertThat(game.isFinished()).isFalse();
    }

    /**
     * 봇이 이미 세 단어를 냈고 사용자가 "사과"를 낸 대전. 봇이 이을 쉬운 단어("과자")도 있다.
     */
    private Game gameWithThreeBotWords(GameDifficulty difficulty) {
        Game game = gameService.startForGuest("guest-token-for-bot-test", null, difficulty);
        addTurn(game, "T-1", "나무", PlayerType.USER);
        addTurn(game, "T-2", "무기", PlayerType.BOT);
        addTurn(game, "T-3", "기차", PlayerType.USER);
        addTurn(game, "T-4", "차표", PlayerType.BOT);
        addTurn(game, "T-5", "표지", PlayerType.USER);
        addTurn(game, "T-6", "지도", PlayerType.BOT);
        addTurn(game, "T-7", "사과", PlayerType.USER);
        // 쉬운 단어가 없어서 진 것과 구분하려고, 봇이 낼 수 있는 쉬운 단어를 후보로 준다.
        doReturn(List.of(EASY_WORD)).when(dictionaryService).findNounsStartingWith('과');

        return game;
    }

    @Test
    @DisplayName("쉬움 봇이 포기하면 이을 쉬운 단어가 있어도 사용자 승리(NO_WORD)로 끝낸다.")
    void t19() {
        Game game = gameWithThreeBotWords(GameDifficulty.EASY);

        assertThat(select(game)).isEmpty();
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
    }

    @Test
    @DisplayName("어려움 봇은 포기하지 않고 단어를 낸다.")
    void t20() {
        Game game = gameWithThreeBotWords(GameDifficulty.HARD);

        assertThat(select(game)).map(DictionaryEntry::name).contains("과자");
        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("쉬움 봇이 두 단어만 냈으면 포기 확률이 1이어도 단어를 낸다.")
    void t21() {
        Game game = gameService.startForGuest("guest-token-for-bot-test", null, GameDifficulty.EASY);
        addTurn(game, "T-1", "나무", PlayerType.USER);
        addTurn(game, "T-2", "무기", PlayerType.BOT);
        addTurn(game, "T-3", "기차", PlayerType.USER);
        addTurn(game, "T-4", "차표", PlayerType.BOT);
        addTurn(game, "T-5", "사과", PlayerType.USER);
        doReturn(List.of(EASY_WORD)).when(dictionaryService).findNounsStartingWith('과');

        // 쓴 단어 5개에서 봇이 낸 수를 3으로 잘못 세면 여기서 포기해 버린다.
        assertThat(select(game)).map(DictionaryEntry::name).contains("과자");
        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("사전 API 키가 없어 가짜 사전을 쓸 때도 쉬움 봇이 단어를 낸다.")
    void t22() {
        Game game = gameService.startForGuest("guest-token-for-bot-test", null, GameDifficulty.EASY);
        addTurn(game, "T-1", "사과", PlayerType.USER);

        // 후보를 바꿔 끼우지 않는다. 가짜 사전의 단어가 쉬운 단어로 판정되는지 보려는 것이다.
        assertThat(select(game)).map(DictionaryEntry::name).contains("과자");
        assertThat(game.isFinished()).isFalse();
    }
}
