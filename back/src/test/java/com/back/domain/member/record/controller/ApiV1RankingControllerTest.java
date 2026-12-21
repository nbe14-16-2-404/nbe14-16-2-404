package com.back.domain.member.record.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.service.GameService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1RankingControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private MemberService memberService;
    @Autowired
    private EntityManager em;

    private Member member(String username) {
        return memberService.findByUsername(username).get();
    }

    // 끝난 대전을 winCount승 loseCount패만큼 만든다.
    private void finishedGames(String username, int winCount, int loseCount) {
        Member member = member(username);

        for (int i = 0; i < winCount + loseCount; i++) {
            Game game = gameService.startForMember(member);
            boolean win = i < winCount;

            gameService.finish(
                    game,
                    win ? GameResult.WIN : GameResult.LOSE,
                    win ? GameEndReason.NO_WORD : GameEndReason.SURRENDER
            );
        }

        em.flush();
    }

    @Test
    @DisplayName("랭킹, 10판 이상인 회원만 승률 높은 순으로, 승률이 같으면 승리 수 많은 순으로 나온다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        finishedGames("user1", 5, 5);   // 50%, 5승
        finishedGames("user2", 8, 2);   // 80%
        finishedGames("user3", 10, 10); // 50%, 10승
        finishedGames("admin", 9, 0);   // 100%지만 9판이라 빠진다

        // 세면 안 되는 대전: 진행 중인 대전, 게스트 대전
        gameService.startForMember(member("user2"));
        gameService.finish(gameService.startForGuest("guest-token"), GameResult.WIN, GameEndReason.NO_WORD);
        em.flush();

        Member user2 = member("user2");

        mvc
                .perform(get("/api/v1/rankings"))
                .andDo(print())
                .andExpect(handler().handlerType(ApiV1RankingController.class))
                .andExpect(handler().methodName("getItems"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("랭킹입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(3))
                .andExpect(jsonPath("$.data.content[0].rank").value(1))
                .andExpect(jsonPath("$.data.content[0].memberId").value(user2.getId()))
                .andExpect(jsonPath("$.data.content[0].nickname").value(user2.getNickname()))
                .andExpect(jsonPath("$.data.content[0].profileImgUrl").value(user2.getProfileImgUrlOrDefault()))
                .andExpect(jsonPath("$.data.content[0].winCount").value(8))
                .andExpect(jsonPath("$.data.content[0].totalGames").value(10))
                .andExpect(jsonPath("$.data.content[0].winRate").value(80.0))
                .andExpect(jsonPath("$.data.content[1].rank").value(2))
                .andExpect(jsonPath("$.data.content[1].memberId").value(member("user3").getId()))
                .andExpect(jsonPath("$.data.content[1].winRate").value(50.0))
                .andExpect(jsonPath("$.data.content[2].rank").value(3))
                .andExpect(jsonPath("$.data.content[2].memberId").value(member("user1").getId()))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(20))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(1));
    }

    @Test
    @DisplayName("랭킹, 승률과 승리 수가 같으면 같은 순위이고 페이지가 넘어가도 이어진다")
    @WithUserDetails("user1")
    void t2() throws Exception {
        finishedGames("user1", 8, 2); // 1위
        finishedGames("user2", 5, 5); // 공동 2위
        finishedGames("user3", 5, 5); // 공동 2위
        finishedGames("admin", 2, 8); // 4위

        mvc
                .perform(get("/api/v1/rankings?page=1&pageSize=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].rank").value(1))
                .andExpect(jsonPath("$.data.content[1].rank").value(2))
                .andExpect(jsonPath("$.data.content[1].memberId").value(member("user2").getId()))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(4))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));

        mvc
                .perform(get("/api/v1/rankings?page=2&pageSize=2"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].rank").value(2))
                .andExpect(jsonPath("$.data.content[0].memberId").value(member("user3").getId()))
                .andExpect(jsonPath("$.data.content[1].rank").value(4))
                .andExpect(jsonPath("$.data.content[1].memberId").value(member("admin").getId()))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2));
    }

    @Test
    @DisplayName("랭킹, 승률 차이가 아주 작아도 승률이 높은 회원이 앞이고 순위가 거꾸로 나오지 않는다")
    @WithUserDetails("user1")
    void t7() throws Exception {
        // 표시되는 승률은 둘 다 66.7이지만 실제로는 user2(0.667)가 user1(0.6666...)보다 높다.
        // 승률이 같은 값으로 잘리면 승리 수가 많은 user3·user2 순서가 뒤바뀐다.
        finishedGames("user1", 10, 5);     // 10/15 = 0.66666...
        finishedGames("user2", 667, 333);  // 667/1000 = 0.667
        finishedGames("user3", 200, 100);  // 200/300 = 0.66666..., user1과 승률이 같고 승리 수가 많다

        mvc
                .perform(get("/api/v1/rankings"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].memberId").value(member("user2").getId()))
                .andExpect(jsonPath("$.data.content[0].rank").value(1))
                .andExpect(jsonPath("$.data.content[0].winRate").value(66.7))
                .andExpect(jsonPath("$.data.content[1].memberId").value(member("user3").getId()))
                .andExpect(jsonPath("$.data.content[1].rank").value(2))
                .andExpect(jsonPath("$.data.content[2].memberId").value(member("user1").getId()))
                .andExpect(jsonPath("$.data.content[2].rank").value(3))
                .andExpect(jsonPath("$.data.content[2].winRate").value(66.7));
    }

    @Test
    @DisplayName("랭킹, 랭킹의 순위는 내 기록의 순위와 같다")
    @WithUserDetails("user1")
    void t3() throws Exception {
        finishedGames("user1", 5, 5);
        finishedGames("user2", 8, 2);

        mvc
                .perform(get("/api/v1/rankings"))
                .andExpect(jsonPath("$.data.content[1].memberId").value(member("user1").getId()))
                .andExpect(jsonPath("$.data.content[1].rank").value(2));

        mvc
                .perform(get("/api/v1/members/me/stats"))
                .andExpect(jsonPath("$.data.rank").value(2));
    }

    @Test
    @DisplayName("랭킹, 10판 이상인 회원이 없으면 빈 목록")
    @WithUserDetails("user1")
    void t4() throws Exception {
        finishedGames("user1", 9, 0);

        mvc
                .perform(get("/api/v1/rankings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(0));
    }

    @Test
    @DisplayName("랭킹, page(1~1000)·pageSize(1~100)가 범위를 벗어나면 400-1")
    @WithUserDetails("user1")
    void t5() throws Exception {
        // page=21474838&pageSize=100은 page × pageSize(건너뛸 개수)가 int 범위를 넘는 값이다. 상한이 없으면 500-1이 난다. (WORD-65)
        for (String query : new String[]{"page=0", "pageSize=0", "pageSize=101", "page=1001", "page=21474838&pageSize=100"}) {
            mvc
                    .perform(get("/api/v1/rankings?" + query))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
        }

        // 상한(1000)까지는 정상 응답이다. 데이터가 없는 쪽이라 빈 목록이 온다.
        mvc
                .perform(get("/api/v1/rankings?page=1000"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("랭킹, 로그인하지 않으면 401-1")
    void t6() throws Exception {
        mvc
                .perform(get("/api/v1/rankings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }
}
