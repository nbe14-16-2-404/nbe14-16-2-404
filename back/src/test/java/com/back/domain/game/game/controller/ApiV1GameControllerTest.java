package com.back.domain.game.game.controller;

import com.back.domain.game.game.entity.Game;
import com.jayway.jsonpath.JsonPath;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1GameControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameRepository gameRepository;
    @Autowired
    private GameService gameService;
    @Autowired
    private MemberService memberService;
    @Autowired
    private WordRepository wordRepository;

    // 턴이 있는 대전을 만들 때 쓰는 테스트용 단어. dictionaryCode는 다른 테스트와 겹치지 않게 9로 시작하는 값을 쓴다.
    private Word word(String code, String name) {
        return wordRepository.save(new Word(code, name, name + "의 뜻.", "명사"));
    }

    @Test
    @DisplayName("게스트 대전 시작 - guestToken 쿠키 발급, DB 저장 확인")
    void t1() throws Exception {
        ResultActions resultActions = mvc
                .perform(post("/api/v1/games"))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("start"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.msg").value("대전이 시작되었습니다."))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.guest").value(true))
                .andExpect(cookie().exists("guestToken"));

        // DB 저장 확인: 응답의 id로 게임을 찾고, 쿠키의 guestToken과 같은지 확인
        MvcResult mvcResult = resultActions.andReturn();
        long gameId = ((Number) JsonPath.read(mvcResult.getResponse().getContentAsString(), "$.data.id")).longValue();
        Cookie guestTokenCookie = mvcResult.getResponse().getCookie("guestToken");

        Game game = gameRepository.findById(gameId).get();

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.getMember()).isNull();
        assertThat(game.getGuestToken()).isEqualTo(guestTokenCookie.getValue());
    }

    @Test
    @DisplayName("회원 대전 시작 - guestToken 쿠키 없음, DB 저장 확인")
    @WithUserDetails("user1")
    void t2() throws Exception {
        ResultActions resultActions = mvc
                .perform(post("/api/v1/games"))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("start"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.guest").value(false))
                .andExpect(cookie().doesNotExist("guestToken"));

        // DB 저장 확인: 응답의 id로 게임을 찾고, 회원이 user1인지 확인
        MvcResult mvcResult = resultActions.andReturn();
        long gameId = ((Number) JsonPath.read(mvcResult.getResponse().getContentAsString(), "$.data.id")).longValue();

        Game game = gameRepository.findById(gameId).get();

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.getGuestToken()).isNull();
        assertThat(game.getMember().getUsername()).isEqualTo("user1");
    }

    @Test
    @DisplayName("대전 조회 - 회원 본인 대전")
    @WithUserDetails("user1")
    void t3() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("getItem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(game.getId()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.guest").value(false));
    }

    @Test
    @DisplayName("대전 조회 - 게스트 본인 대전 (guestToken 쿠키 일치)")
    void t4() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/games/" + game.getId())
                                .cookie(new Cookie("guestToken", "guest-token-owner"))
                )
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("getItem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(game.getId()))
                .andExpect(jsonPath("$.guest").value(true));
    }

    @Test
    @DisplayName("대전 조회 - 다른 회원의 대전이면 403-2")
    @WithUserDetails("user1")
    void t5() throws Exception {
        Member user2 = memberService.findByUsername("user2").get();
        Game game = gameService.startForMember(user2);

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("getItem"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"))
                .andExpect(jsonPath("$.msg").value("본인의 대전이 아닙니다."));
    }

    @Test
    @DisplayName("대전 조회 - 게스트 대전인데 guestToken이 다르면 403-2")
    void t6() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/games/" + game.getId())
                                .cookie(new Cookie("guestToken", "guest-token-other"))
                )
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("대전 조회 - 게스트 대전인데 guestToken 쿠키가 없으면 403-2")
    void t7() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("대전 조회 - 회원 대전을 비로그인으로 조회하면 403-2")
    void t8() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("대전 조회 - 없는 대전이면 404-1")
    @WithUserDetails("user1")
    void t9() throws Exception {
        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/999999"))
                .andDo(print());

        resultActions
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"))
                .andExpect(jsonPath("$.msg").value("존재하지 않는 대전입니다."));
    }

    @Test
    @DisplayName("기권 - 회원 본인 대전은 패배(SURRENDER)로 끝난다")
    @WithUserDetails("user1")
    void t10() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);

        ResultActions resultActions = mvc
                .perform(post("/api/v1/games/" + game.getId() + "/surrender"))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("surrender"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("기권했습니다."))
                .andExpect(jsonPath("$.data.status").value("FINISHED"))
                .andExpect(jsonPath("$.data.result").value("LOSE"))
                .andExpect(jsonPath("$.data.endReason").value("SURRENDER"))
                .andExpect(jsonPath("$.data.endedAt").isNotEmpty());

        Game saved = gameRepository.findById(game.getId()).get();

        assertThat(saved.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(saved.getResult()).isEqualTo(GameResult.LOSE);
        assertThat(saved.getEndReason()).isEqualTo(GameEndReason.SURRENDER);
        assertThat(saved.getEndedAt()).isNotNull();
    }

    @Test
    @DisplayName("기권 - 게스트 본인 대전 (guestToken 쿠키 일치)")
    void t11() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(
                        post("/api/v1/games/" + game.getId() + "/surrender")
                                .cookie(new Cookie("guestToken", "guest-token-owner"))
                )
                .andDo(print());

        resultActions
                .andExpect(handler().methodName("surrender"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.result").value("LOSE"));
    }

    @Test
    @DisplayName("기권 - 다른 회원의 대전이면 403-2, 대전은 그대로 진행 중")
    @WithUserDetails("user1")
    void t12() throws Exception {
        Member user2 = memberService.findByUsername("user2").get();
        Game game = gameService.startForMember(user2);

        ResultActions resultActions = mvc
                .perform(post("/api/v1/games/" + game.getId() + "/surrender"))
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(gameRepository.findById(game.getId()).get().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("기권 - 이미 끝난 대전이면 400-6")
    @WithUserDetails("user1")
    void t13() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);
        gameService.surrender(game);

        ResultActions resultActions = mvc
                .perform(post("/api/v1/games/" + game.getId() + "/surrender"))
                .andDo(print());

        resultActions
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-6"))
                .andExpect(jsonPath("$.msg").value("이미 끝난 대전입니다."));
    }

    @Test
    @DisplayName("기권 - 없는 대전이면 404-1")
    @WithUserDetails("user1")
    void t14() throws Exception {
        ResultActions resultActions = mvc
                .perform(post("/api/v1/games/999999/surrender"))
                .andDo(print());

        resultActions
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("대전 시작 - 회원에게 진행 중인 대전이 있으면 그 대전은 기권패로 끝난다")
    @WithUserDetails("user1")
    void t15() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game previous = gameService.startForMember(user1);

        ResultActions resultActions = mvc
                .perform(post("/api/v1/games"))
                .andDo(print());

        resultActions
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        Game saved = gameRepository.findById(previous.getId()).get();

        assertThat(saved.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(saved.getResult()).isEqualTo(GameResult.LOSE);
        assertThat(saved.getEndReason()).isEqualTo(GameEndReason.SURRENDER);
    }

    @Test
    @DisplayName("대전 시작 - 게스트가 이전 guestToken 쿠키를 들고 오면 이전 대전은 기권패, 새 토큰 발급")
    void t16() throws Exception {
        Game previous = gameService.startForGuest("guest-token-previous");

        ResultActions resultActions = mvc
                .perform(
                        post("/api/v1/games")
                                .cookie(new Cookie("guestToken", "guest-token-previous"))
                )
                .andDo(print());

        resultActions
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.guest").value(true))
                .andExpect(cookie().exists("guestToken"));

        String newGuestToken = resultActions.andReturn().getResponse().getCookie("guestToken").getValue();

        assertThat(newGuestToken).isNotEqualTo("guest-token-previous");
        assertThat(gameRepository.findById(previous.getId()).get().getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(gameRepository.findById(previous.getId()).get().getResult()).isEqualTo(GameResult.LOSE);
    }

    @Test
    @DisplayName("기권 - 게스트 대전인데 guestToken 쿠키가 없으면 403-2, 대전은 그대로 진행 중")
    void t17() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(post("/api/v1/games/" + game.getId() + "/surrender"))
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(gameRepository.findById(game.getId()).get().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("기권 - 게스트 대전인데 guestToken이 다르면 403-2, 대전은 그대로 진행 중")
    void t18() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(
                        post("/api/v1/games/" + game.getId() + "/surrender")
                                .cookie(new Cookie("guestToken", "guest-token-other"))
                )
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(gameRepository.findById(game.getId()).get().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("대전 시작 - 방금 만든 대전이라 turns는 빈 목록, nextChar는 null")
    void t19() throws Exception {
        ResultActions resultActions = mvc
                .perform(post("/api/v1/games"))
                .andDo(print());

        resultActions
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.turns").isArray())
                .andExpect(jsonPath("$.data.turns").isEmpty())
                .andExpect(jsonPath("$.data.nextChar").doesNotExist())
                // 첫 턴에는 이을 글자가 없으므로 빈 목록이다. (null이 아니라서 화면이 null 검사를 하지 않아도 된다)
                // isEmpty()만 쓰면 null도 통과한다(ObjectUtils.isEmpty). 배열인지 먼저 확인해 "null이 아니라 빈 목록" 계약을 지킨다.
                .andExpect(jsonPath("$.data.nextChars").isArray())
                .andExpect(jsonPath("$.data.nextChars").isEmpty());
    }

    @Test
    @DisplayName("대전 조회 - 지금까지의 턴을 turnNumber 오름차순으로 주고, nextChar는 마지막 단어의 끝 글자")
    void t20() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");
        gameService.addTurn(game, word("910001", "사과"), PlayerType.USER);
        gameService.addTurn(game, word("910002", "과자"), PlayerType.BOT);

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/games/" + game.getId())
                                .cookie(new Cookie("guestToken", "guest-token-owner"))
                )
                .andDo(print());

        resultActions
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.turns.length()").value(2))
                .andExpect(jsonPath("$.turns[0].turnNumber").value(1))
                .andExpect(jsonPath("$.turns[0].playerType").value("USER"))
                .andExpect(jsonPath("$.turns[0].word.name").value("사과"))
                .andExpect(jsonPath("$.turns[1].turnNumber").value(2))
                .andExpect(jsonPath("$.turns[1].playerType").value("BOT"))
                .andExpect(jsonPath("$.turns[1].word.name").value("과자"))
                .andExpect(jsonPath("$.nextChar").value("자"))
                // "자"는 두음법칙 대상이 아니라 원래 글자 하나뿐이다.
                .andExpect(jsonPath("$.nextChars.length()").value(1))
                .andExpect(jsonPath("$.nextChars[0]").value("자"));
    }

    @Test
    @DisplayName("기권 - 결과 화면에서 쓸 수 있도록 이번 판 턴을 함께 준다")
    @WithUserDetails("user1")
    void t21() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);
        gameService.addTurn(game, word("910011", "사과"), PlayerType.USER);

        ResultActions resultActions = mvc
                .perform(post("/api/v1/games/" + game.getId() + "/surrender"))
                .andDo(print());

        resultActions
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.status").value("FINISHED"))
                .andExpect(jsonPath("$.data.turns.length()").value(1))
                .andExpect(jsonPath("$.data.turns[0].word.name").value("사과"))
                .andExpect(jsonPath("$.data.nextChar").value("과"));
    }

    @Test
    @DisplayName("대전 시작 - 난이도를 보내면 그 난이도로 시작한다 (게스트)")
    void t22() throws Exception {
        mvc
                .perform(post("/api/v1/games")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"difficulty": "EASY"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.difficulty").value("EASY"));
    }

    @Test
    @DisplayName("대전 시작 - 난이도를 보내면 그 난이도로 시작하고, 조회해도 같다 (회원)")
    @WithUserDetails("user1")
    void t23() throws Exception {
        String startResponse = mvc
                .perform(post("/api/v1/games")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"difficulty": "EASY"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.difficulty").value("EASY"))
                .andReturn().getResponse().getContentAsString();

        int gameId = JsonPath.read(startResponse, "$.data.id");

        mvc
                .perform(get("/api/v1/games/" + gameId))
                .andExpect(jsonPath("$.difficulty").value("EASY"));
    }

    @Test
    @DisplayName("대전 시작 - 난이도를 보내지 않으면 어려움이다 (본문이 없거나 난이도가 없을 때)")
    void t24() throws Exception {
        mvc
                .perform(post("/api/v1/games"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.difficulty").value("HARD"));

        mvc
                .perform(post("/api/v1/games")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.difficulty").value("HARD"));
    }

    @Test
    @DisplayName("대전 시작 - 없는 난이도를 보내면 400-1")
    void t25() throws Exception {
        mvc
                .perform(post("/api/v1/games")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"difficulty": "NORMAL"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("대전 조회 - 마지막 단어가 두음법칙 대상 글자로 끝나면 nextChars에 바뀐 글자도 담는다")
    void t26() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");
        gameService.addTurn(game, word("910021", "노력"), PlayerType.BOT);

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/games/" + game.getId())
                                .cookie(new Cookie("guestToken", "guest-token-owner"))
                )
                .andDo(print());

        // 원래 글자가 항상 첫 번째다. 화면이 첫 글자를 강조할 수 있게 순서를 보장한다.
        resultActions
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextChar").value("력"))
                .andExpect(jsonPath("$.nextChars.length()").value(2))
                .andExpect(jsonPath("$.nextChars[0]").value("력"))
                .andExpect(jsonPath("$.nextChars[1]").value("역"));
    }
}
