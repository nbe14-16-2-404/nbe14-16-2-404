package com.back.domain.member.record.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1MemberStatsTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private MemberService memberService;
    @Autowired
    private WordRepository wordRepository;
    @Autowired
    private EntityManager em;

    private final List<Word> words = new ArrayList<>();

    // n번째 테스트 단어. 한 판에서 같은 단어를 두 번 쓸 수 없어서 턴마다 다른 단어를 쓴다.
    private Word word(int n) {
        while (words.size() <= n) {
            String name = "기록단어" + words.size();
            words.add(wordRepository.save(new Word("STATS-" + name, name, name + "의 뜻.", "명사")));
        }

        return words.get(n);
    }

    // 턴을 turnCount개 잇고 끝난 대전 하나를 만든다.
    private Game finishedGame(String username, GameResult result, int turnCount) {
        Member member = memberService.findByUsername(username).get();
        Game game = gameService.startForMember(member);

        for (int i = 0; i < turnCount; i++) {
            gameService.addTurn(game, word(i), i % 2 == 0 ? PlayerType.USER : PlayerType.BOT);
        }

        gameService.finish(
                game,
                result,
                result == GameResult.WIN ? GameEndReason.NO_WORD : GameEndReason.SURRENDER
        );

        return game;
    }

    private void finishedGames(String username, int winCount, int loseCount) {
        for (int i = 0; i < winCount; i++) finishedGame(username, GameResult.WIN, 0);
        for (int i = 0; i < loseCount; i++) finishedGame(username, GameResult.LOSE, 0);
    }

    @Test
    @DisplayName("내 기록, 끝난 내 대전만 센다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        finishedGame("user1", GameResult.WIN, 3);
        finishedGame("user1", GameResult.WIN, 7);
        finishedGame("user1", GameResult.LOSE, 5);

        // 세면 안 되는 대전: 다른 회원의 끝난 대전, 게스트 대전, 진행 중인 내 대전(턴이 더 길다)
        finishedGame("user2", GameResult.WIN, 9);
        gameService.finish(gameService.startForGuest("guest-token"), GameResult.WIN, GameEndReason.NO_WORD);
        Game inProgress = gameService.startForMember(memberService.findByUsername("user1").get());
        for (int i = 0; i < 12; i++) gameService.addTurn(inProgress, word(i), PlayerType.USER);
        em.flush();

        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andDo(print())
                .andExpect(handler().handlerType(ApiV1MemberRecordController.class))
                .andExpect(handler().methodName("getStats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("내 기록입니다."))
                .andExpect(jsonPath("$.data.totalGames").value(3))
                .andExpect(jsonPath("$.data.winCount").value(2))
                .andExpect(jsonPath("$.data.loseCount").value(1))
                .andExpect(jsonPath("$.data.winRate").value(66.7))
                .andExpect(jsonPath("$.data.rank").doesNotExist())
                .andExpect(jsonPath("$.data.longestChain").value(7));
    }

    @Test
    @DisplayName("내 기록, 끝난 대전이 없으면 모두 0이고 순위는 null")
    @WithUserDetails("user1")
    void t2() throws Exception {
        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalGames").value(0))
                .andExpect(jsonPath("$.data.winCount").value(0))
                .andExpect(jsonPath("$.data.loseCount").value(0))
                .andExpect(jsonPath("$.data.winRate").value(0.0))
                .andExpect(jsonPath("$.data.rank").value((Object) null))
                .andExpect(jsonPath("$.data.longestChain").value(0));
    }

    @Test
    @DisplayName("내 기록, 9판이면 순위가 없고 10판이 되면 순위가 나온다")
    @WithUserDetails("user1")
    void t3() throws Exception {
        finishedGames("user1", 5, 4);
        em.flush();

        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalGames").value(9))
                .andExpect(jsonPath("$.data.rank").value((Object) null));

        finishedGames("user1", 0, 1);
        em.flush();

        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalGames").value(10))
                .andExpect(jsonPath("$.data.winRate").value(50.0))
                .andExpect(jsonPath("$.data.rank").value(1));
    }

    @Test
    @DisplayName("내 기록, 순위는 승률이 높은 순이고 승률이 같으면 승리 수가 많은 순이다")
    @WithUserDetails("user1")
    void t4() throws Exception {
        finishedGames("user1", 5, 5);   // 50%, 5승
        finishedGames("user2", 8, 2);   // 80%: user1보다 앞선다
        finishedGames("user3", 10, 10); // 50%, 10승: 승률은 같지만 승리 수가 많아 앞선다
        finishedGames("admin", 9, 0);   // 100%지만 9판이라 랭킹에 들지 않는다
        em.flush();

        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.winRate").value(50.0))
                .andExpect(jsonPath("$.data.rank").value(3));
    }

    @Test
    @DisplayName("내 기록, 승률과 승리 수가 같으면 같은 순위다")
    @WithUserDetails("user1")
    void t5() throws Exception {
        finishedGames("user1", 5, 5);
        finishedGames("user2", 5, 5);
        em.flush();

        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rank").value(1));
    }

    @Test
    @DisplayName("내 기록, 로그인하지 않으면 401-1")
    void t6() throws Exception {
        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }

    @Test
    @DisplayName("API 문서, 내 기록의 순위는 null일 수 있다고 표시한다")
    void t7() throws Exception {
        // 프론트 타입(schema.d.ts)이 이 문서에서 만들어진다. 표시가 빠지면 화면 코드가 null을 놓친다.
        mvc
                .perform(get("/v3/api-docs/apiV1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.MemberStatsDto.properties.rank.type[?(@ == 'null')]").exists())
                .andExpect(jsonPath("$.components.schemas.MemberStatsDto.properties.rank.type[?(@ == 'integer')]").exists());
    }
}
