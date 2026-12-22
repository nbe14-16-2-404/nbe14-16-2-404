package com.back.domain.word.word.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 끝말잇기 규칙별로 정해진 resultCode가 나오는지 확인한다.
 * 사전은 FakeDictionaryService를 쓴다. (사과 → 과자 → …, 수박 ↔ 박수, 개나리 → 이름 등)
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional // 테스트가 끝나면 롤백해서 다른 테스트에 대전·턴이 남지 않게 한다
// 개발자 PC의 .env에 사전 API 키가 있어도 가짜 사전으로 검사하도록 값을 비운다.
@TestPropertySource(properties = "custom.dictionary.apiKey=")
public class WordRuleValidatorTest {
    @Autowired
    private WordRuleValidator wordRuleValidator;
    @Autowired
    private GameService gameService;
    @Autowired
    private WordRepository wordRepository;

    /**
     * 테스트마다 새 게스트 대전을 만든다.
     */
    private Game newGame() {
        return gameService.startForGuest("guest-token-for-rule-test");
    }

    /**
     * 이미 낸 단어를 만든다: Word를 저장하고 그 단어로 턴을 하나 쌓는다.
     */
    private void addTurn(Game game, String code, String name, PlayerType playerType) {
        Word word = wordRepository.save(new Word(code, name, name + "의 뜻.", "명사"));
        gameService.addTurn(game, word, playerType);
    }

    /**
     * 단어 제출과 같은 순서로 검사한다: 사전 없이 하는 규칙 검사 → 사전 조회.
     * 실제 제출(GameTurnService.submit)에서는 두 단계 사이에 트랜잭션이 끊기지만, 규칙별 resultCode는 같다.
     */
    private DictionaryEntry validate(Game game, String name) {
        wordRuleValidator.checkRules(game, name);
        return wordRuleValidator.findNoun(name);
    }

    /**
     * 예외 타입만 보면 다섯 규칙이 구분되지 않으므로 resultCode까지 확인한다.
     * ServiceException의 메시지는 "resultCode : msg" 형식이다.
     */
    private void assertRejected(Game game, String name, String resultCode) {
        assertThatThrownBy(() -> validate(game, name))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith(resultCode + " : ");
    }

    @Test
    @DisplayName("첫 턴에는 앞 글자 검사 없이 사전에 있는 명사면 통과한다.")
    void t1() {
        Game game = newGame();

        DictionaryEntry entry = validate(game, "사과");

        assertThat(entry.name()).isEqualTo("사과");
        assertThat(entry.partOfSpeech()).isEqualTo("명사");
    }

    @Test
    @DisplayName("이전 단어의 끝 글자로 시작하는 단어는 통과한다.")
    void t2() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        assertThat(validate(game, "과자").name()).isEqualTo("과자");
    }

    @Test
    @DisplayName("400-2: 앞 글자가 이전 단어의 끝 글자와 다르면 거절한다.")
    void t3() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        assertRejected(game, "기차", "400-2");
    }

    @Test
    @DisplayName("400-3: 이번 대전에서 이미 쓴 단어는 거절한다.")
    void t4() {
        Game game = newGame();
        // 수박 → 박수 다음에 다시 "수박": 앞 글자는 맞아서 400-2를 통과하고, 중복 검사에서 걸린다.
        // 이미 낸 "수박"(사전 번호 T-1)과 가짜 사전의 "수박"(FAKE-…)은 번호가 다르다. 글자로 비교하므로 중복이다.
        addTurn(game, "T-1", "수박", PlayerType.USER);
        addTurn(game, "T-2", "박수", PlayerType.BOT);

        assertRejected(game, "수박", "400-3");
    }

    @Test
    @DisplayName("400-4: 한 글자 단어는 거절한다.")
    void t5() {
        Game game = newGame();

        assertRejected(game, "가", "400-4");
    }

    @Test
    @DisplayName("400-4: 빈 문자열과 null도 글자 수 부족으로 거절한다.")
    void t6() {
        Game game = newGame();

        assertRejected(game, "", "400-4");
        assertRejected(game, null, "400-4");
    }

    @Test
    @DisplayName("400-5: 앞 글자는 맞지만 사전에 없는 단어는 거절한다.")
    void t7() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        assertRejected(game, "과일", "400-5");
    }

    @Test
    @DisplayName("400-6: 이미 끝난 대전에는 단어를 낼 수 없다.")
    void t8() {
        Game game = newGame();
        gameService.surrender(game);

        assertRejected(game, "사과", "400-6");
    }

    @Test
    @DisplayName("400-5: 한글 음절이 아닌 글자가 있으면 사전을 조회하지 않고 거절한다.")
    void t9() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        // 앞 공백: 호출하는 쪽이 공백 제거를 잊어도 앞 글자 불일치(400-2)가 아니라 400-5로 안내된다.
        assertRejected(game, " 과자", "400-5");
        assertRejected(game, "과자 ", "400-5");
        // 공백만 두 칸이면 글자 수(400-4)는 통과하지만 여기서 걸린다.
        assertRejected(game, "  ", "400-5");
        assertRejected(game, "apple", "400-5");
        assertRejected(game, "과자1", "400-5");
        // 자음·모음만 있는 글자는 완성된 음절이 아니다.
        assertRejected(game, "ㄱㅏ", "400-5");
    }

    @Test
    @DisplayName("두음법칙: '리'로 끝난 뒤 '이'로 시작하는 단어를 이을 수 있다.")
    void t10() {
        Game game = newGame();
        addTurn(game, "T-1", "개나리", PlayerType.USER);

        assertThat(validate(game, "이름").name()).isEqualTo("이름");
        // 두음법칙 대상이 아닌 글자는 그대로 400-2다.
        assertRejected(game, "사과", "400-2");
    }

    @Test
    @DisplayName("여러 규칙에 함께 걸리면 앞 순서의 규칙이 먼저 적용된다.")
    void t11() {
        Game game = newGame();
        addTurn(game, "T-1", "사과", PlayerType.USER);

        // "가"는 글자 수(400-4)와 앞 글자(400-2)에 모두 걸린다. 글자 수 검사가 먼저다.
        assertRejected(game, "가", "400-4");

        // 끝난 대전이면 다른 규칙보다 400-6이 먼저다.
        gameService.surrender(game);
        assertRejected(game, "가", "400-6");
    }

    @Test
    @DisplayName("400-2 메시지: 두음법칙으로 허용되는 글자도 함께 알려 준다.")
    void t12() {
        Game game = newGame();
        addTurn(game, "T-1", "노력", PlayerType.USER);

        // 원래 글자만 알려 주면 "역"으로 이을 수 있다는 걸 사용자가 모른다. (WORD-71)
        assertThatThrownBy(() -> validate(game, "사과"))
                .isInstanceOf(ServiceException.class)
                .hasMessage("400-2 : '력' 또는 '역'(으)로 시작하는 단어를 입력해 주세요.");
    }

    @Test
    @DisplayName("400-2 메시지: 두음법칙 대상이 아닌 글자는 그 글자만 알려 준다.")
    void t13() {
        Game game = newGame();
        addTurn(game, "T-1", "학교", PlayerType.USER);

        // "교"는 ㄱ으로 시작해 두음법칙 대상이 아니다. ("요"로 이을 수 없다)
        assertThatThrownBy(() -> validate(game, "사과"))
                .isInstanceOf(ServiceException.class)
                .hasMessage("400-2 : '교'(으)로 시작하는 단어를 입력해 주세요.");
    }
}
