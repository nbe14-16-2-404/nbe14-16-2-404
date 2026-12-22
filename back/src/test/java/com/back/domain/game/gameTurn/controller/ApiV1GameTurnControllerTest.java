package com.back.domain.game.gameTurn.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.WordService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 단어 제출 API(POST /api/v1/games/{gameId}/turns)를 요청부터 DB 저장까지 확인한다.
 * 사전은 FakeDictionaryService를 쓴다. (사과 → 과자, 가방 → 방학 → 학교 → 교실 → 실수 → 수박 ↔ 박수, 구름은 막다른 단어)
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional // 테스트가 끝나면 롤백해서 다른 테스트에 대전·턴이 남지 않게 한다
// 개발자 PC의 .env에 사전 API 키가 있어도 가짜 사전으로 검사하도록 값을 비운다.
@TestPropertySource(properties = "custom.dictionary.apiKey=")
public class ApiV1GameTurnControllerTest {
    private static final String GUEST_TOKEN = "guest-token-turn-api";

    @Autowired
    private MockMvc mvc;
    // 실제 빈을 감싼 스파이. 평소에는 원래대로 동작하고, t16에서만 중복 검사 결과를 바꿔 끼운다.
    @MockitoSpyBean
    private GameService gameService;
    @Autowired
    private MemberService memberService;
    @Autowired
    private WordService wordService;
    @Autowired
    private DictionaryService dictionaryService;

    /**
     * 게스트 대전을 새로 만든다.
     */
    private Game newGuestGame() {
        return gameService.startForGuest(GUEST_TOKEN);
    }

    /**
     * 이미 낸 단어를 만든다. 실제 제출과 같은 경로(사전 항목 → Word)로 저장해서, API가 같은 Word 행을 다시 찾게 한다.
     */
    private void addTurn(Game game, String name, PlayerType playerType) {
        gameService.addTurn(game, wordService.findOrCreate(dictionaryService.findNoun(name).get()), playerType);
    }

    /**
     * 게스트 쿠키를 붙여 단어를 제출한다.
     */
    private ResultActions submitAsGuest(long gameId, String name) throws Exception {
        return submit(gameId, name, GUEST_TOKEN);
    }

    /**
     * 단어를 제출한다. guestToken이 null이면 쿠키 없이 보낸다. (회원 요청, 쿠키 없는 요청)
     */
    private ResultActions submit(long gameId, String name, String guestToken) throws Exception {
        var request = post("/api/v1/games/" + gameId + "/turns")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"%s\"}".formatted(name));

        if (guestToken != null) {
            request.cookie(new Cookie("guestToken", guestToken));
        }

        return mvc.perform(request).andDo(print());
    }

    @Test
    @DisplayName("단어 제출 - 게스트: 내 턴과 봇 턴이 함께 나오고 둘 다 저장된다")
    void t1() throws Exception {
        Game game = newGuestGame();

        submitAsGuest(game.getId(), "사과")
                .andExpect(handler().handlerType(ApiV1GameTurnController.class))
                .andExpect(handler().methodName("create"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.msg").value("단어를 제출했습니다."))
                .andExpect(jsonPath("$.data.userTurn.turnNumber").value(1))
                .andExpect(jsonPath("$.data.userTurn.playerType").value("USER"))
                .andExpect(jsonPath("$.data.userTurn.word.name").value("사과"))
                .andExpect(jsonPath("$.data.userTurn.word.id").isNumber())
                // Fake 사전에서 "과"로 시작하는 단어는 "과자"뿐이라 봇이 무작위여도 결과가 하나다.
                .andExpect(jsonPath("$.data.botTurn.turnNumber").value(2))
                .andExpect(jsonPath("$.data.botTurn.playerType").value("BOT"))
                .andExpect(jsonPath("$.data.botTurn.word.name").value("과자"))
                .andExpect(jsonPath("$.data.game.id").value(game.getId()))
                .andExpect(jsonPath("$.data.game.status").value("IN_PROGRESS"))
                // 대전 화면이 다음 글자 안내와 턴 목록을 그릴 수 있게 game에 둘 다 채워 보낸다.
                // "과자"의 끝 글자 "자"가 다음 글자다.
                .andExpect(jsonPath("$.data.game.nextChar").value("자"))
                .andExpect(jsonPath("$.data.game.turns.length()").value(2))
                .andExpect(jsonPath("$.data.game.turns[0].word.name").value("사과"))
                .andExpect(jsonPath("$.data.game.turns[1].word.name").value("과자"));

        List<GameTurn> turns = gameService.findTurns(game);

        assertThat(turns).hasSize(2);
        assertThat(turns.get(0).getWord().getName()).isEqualTo("사과");
        assertThat(turns.get(1).getWord().getName()).isEqualTo("과자");
    }

    @Test
    @DisplayName("단어 제출 - 회원 본인 대전")
    @WithUserDetails("user1")
    void t2() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);

        submit(game.getId(), "사과", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.word.name").value("사과"))
                .andExpect(jsonPath("$.data.botTurn.word.name").value("과자"));
    }

    @Test
    @DisplayName("단어 제출 - 앞뒤 공백은 지우고 처리한다")
    void t3() throws Exception {
        Game game = newGuestGame();

        // DictionaryService는 받은 그대로 찾으므로, 공백을 지우지 않으면 400-5가 난다. (PR #36 리뷰 항목)
        submitAsGuest(game.getId(), "  사과 ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.word.name").value("사과"));
    }

    @Test
    @DisplayName("단어 제출 - 이전 단어의 끝 글자로 시작하지 않으면 400-2, 턴은 저장되지 않는다")
    void t4() throws Exception {
        Game game = newGuestGame();
        addTurn(game, "사과", PlayerType.USER);
        addTurn(game, "과자", PlayerType.BOT);

        submitAsGuest(game.getId(), "기차")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-2"))
                .andExpect(jsonPath("$.msg").value("'자'(으)로 시작하는 단어를 입력해 주세요."));

        assertThat(gameService.findTurns(game)).hasSize(2);
    }

    @Test
    @DisplayName("단어 제출 - 이번 대전에서 이미 쓴 단어면 400-3")
    void t5() throws Exception {
        Game game = newGuestGame();
        addTurn(game, "수박", PlayerType.USER);
        addTurn(game, "박수", PlayerType.BOT);

        // "수"로 시작해서 앞 글자 규칙은 통과하지만 이미 쓴 단어다.
        submitAsGuest(game.getId(), "수박")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-3"));

        assertThat(gameService.findTurns(game)).hasSize(2);
    }

    @Test
    @DisplayName("단어 제출 - 한 글자 단어면 400-4")
    void t6() throws Exception {
        Game game = newGuestGame();

        submitAsGuest(game.getId(), "가")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-4"));
    }

    @Test
    @DisplayName("단어 제출 - 사전에 없거나 명사가 아니면 400-5")
    void t7() throws Exception {
        Game game = newGuestGame();

        submitAsGuest(game.getId(), "먹다")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-5"));

        assertThat(gameService.findTurns(game)).isEmpty();
    }

    @Test
    @DisplayName("단어 제출 - 이미 끝난 대전이면 400-6")
    void t8() throws Exception {
        Game game = newGuestGame();
        gameService.surrender(game);

        submitAsGuest(game.getId(), "사과")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-6"));
    }

    @Test
    @DisplayName("단어 제출 - 단어가 비어 있으면 요청 형식 오류(400-1)")
    void t9() throws Exception {
        Game game = newGuestGame();

        submitAsGuest(game.getId(), "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.startsWith("name-NotBlank-")));
    }

    @Test
    @DisplayName("단어 제출 - 다른 회원의 대전이면 403-2, 턴은 저장되지 않는다")
    @WithUserDetails("user1")
    void t10() throws Exception {
        Member user2 = memberService.findByUsername("user2").get();
        Game game = gameService.startForMember(user2);

        submit(game.getId(), "사과", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(gameService.findTurns(game)).isEmpty();
    }

    @Test
    @DisplayName("단어 제출 - 게스트 대전인데 guestToken이 다르면 403-2")
    void t11() throws Exception {
        Game game = newGuestGame();

        submit(game.getId(), "사과", "guest-token-other")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("단어 제출 - 게스트 대전인데 guestToken 쿠키가 없으면 403-2")
    void t12() throws Exception {
        Game game = newGuestGame();

        submit(game.getId(), "사과", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("단어 제출 - 없는 대전이면 404-1")
    void t13() throws Exception {
        submitAsGuest(Long.MAX_VALUE, "사과")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("단어 제출 - 봇이 이을 단어가 없으면 botTurn 없이 사용자 승리(NO_WORD)로 끝난다")
    void t14() throws Exception {
        Game game = newGuestGame();

        // Fake 사전에는 "름"으로 시작하는 단어가 없다.
        submitAsGuest(game.getId(), "구름")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.word.name").value("구름"))
                .andExpect(jsonPath("$.data.botTurn").doesNotExist())
                .andExpect(jsonPath("$.data.game.status").value("FINISHED"))
                .andExpect(jsonPath("$.data.game.result").value("WIN"))
                .andExpect(jsonPath("$.data.game.endReason").value("NO_WORD"))
                .andExpect(jsonPath("$.data.game.endedAt").isNotEmpty())
                // 결과 화면이 "이번 판 단어"로 그릴 수 있게, 끝난 대전에도 마지막 사용자 턴까지 담아 보낸다.
                .andExpect(jsonPath("$.data.game.turns.length()").value(1))
                .andExpect(jsonPath("$.data.game.turns[0].word.name").value("구름"));

        // 사용자 턴은 저장되고, 봇 턴은 없다.
        assertThat(gameService.findTurns(game)).hasSize(1);
        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
    }

    @Test
    @DisplayName("Fake 사전으로 대전이 끝까지 진행된다")
    void t15() throws Exception {
        Game game = newGuestGame();

        // 이 사슬은 갈림길이 없어서 봇이 무작위로 골라도 흐름이 항상 같다.
        submitAsGuest(game.getId(), "가방").andExpect(jsonPath("$.data.botTurn.word.name").value("방학"));
        submitAsGuest(game.getId(), "학교").andExpect(jsonPath("$.data.botTurn.word.name").value("교실"));
        submitAsGuest(game.getId(), "실수").andExpect(jsonPath("$.data.botTurn.word.name").value("수박"));

        // "박수" 뒤에 올 "수박"은 봇이 이미 썼으므로, 봇이 이을 단어가 없어 사용자가 이긴다.
        submitAsGuest(game.getId(), "박수")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.turnNumber").value(7))
                .andExpect(jsonPath("$.data.botTurn").doesNotExist())
                .andExpect(jsonPath("$.data.game.status").value("FINISHED"));

        assertThat(gameService.findTurns(game))
                .extracting(turn -> turn.getWord().getName())
                .containsExactly("가방", "방학", "학교", "교실", "실수", "수박", "박수");
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);

        // 끝난 대전에는 더 낼 수 없다.
        submitAsGuest(game.getId(), "수박")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-6"));
    }

    @Test
    @DisplayName("단어 제출 - 규칙 검증을 통과해도 DB 유니크 제약에 걸리면 500이 아니라 400-3")
    void t16() throws Exception {
        Game game = newGuestGame();
        addTurn(game, "수박", PlayerType.USER);
        addTurn(game, "박수", PlayerType.BOT);

        // 행 잠금 때문에 정상 흐름에서는 이 상황이 나오지 않는다. 최종 방어선만 따로 확인하려고
        // 규칙 검증의 중복 검사가 "안 쓴 단어"라고 답하게 바꿔, 같은 Word가 DB 제약까지 가게 한다.
        doReturn(false).when(gameService).isWordNameUsed(any(Game.class), eq("수박"));

        submitAsGuest(game.getId(), "수박")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-3"));
    }
}
