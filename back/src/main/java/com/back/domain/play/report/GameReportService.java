package com.back.domain.play.report;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.dto.GameAppDto;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 회원이 공개 게임을 신고하고, 운영자가 모아 본다. 신고한 사람과 신고된 사실은 제작자에게 알리지 않는다.
 * <p>
 * 신고와 처리는 게임 행을 잠그고 하나씩 한다. 같은 회원이 동시에 신고해도 한 줄만 생기고,
 * 비공개로 바꾸는 것과 겹쳐도 비공개된 게임에 신고가 남지 않는다.
 */
@Service
@RequiredArgsConstructor
public class GameReportService {
    private final GameAppRepository gameAppRepository;
    private final GameReportRepository gameReportRepository;

    /** 공개 중이 아닌 게임은 상세 조회처럼 404-1, 자기 게임은 403-8. 이미 신고했으면 이유와 내용을 고친다. */
    @Transactional
    public void report(Member actor, long gameAppId, GameReportReason reason, String detail) {
        String cleanDetail = detail == null ? "" : detail.replace("\0", "").strip(); // PostgreSQL은 \0이 든 글자를 받으면 오류를 낸다
        if (reason == GameReportReason.OTHER && cleanDetail.isEmpty())
            throw new ServiceException("400-1", "기타를 고르면 자세한 내용을 적어 주세요.");

        GameApp gameApp = gameAppRepository.findWithLockById(gameAppId)
                .filter(game -> game.getStatus() == GameAppStatus.PUBLISHED)
                .orElseThrow();
        if (gameApp.getOwner().getId() == actor.getId())
            throw new ServiceException("403-8", "자기 게임은 신고할 수 없습니다.");

        gameReportRepository.findByGameAppIdAndMemberId(gameAppId, actor.getId())
                .ifPresentOrElse(
                        report -> report.reportAgain(reason, cleanDetail),
                        () -> gameReportRepository.save(new GameReport(gameAppId, actor.getId(), reason, cleanDetail)));
    }

    /** 처리되지 않은 신고가 있는 게임. 최근에 신고된 순 */
    @Transactional(readOnly = true)
    public Page<ReportedGameDto> findReportedGames(int page, int pageSize) {
        Page<GameReportCount> counts = gameReportRepository.countUnresolvedByGame(PageRequest.of(page - 1, pageSize));
        // 신고는 발행한 게임에만 있고 발행한 게임은 지울 수 없으므로, 게임이 없는 신고는 없다
        Map<Long, GameApp> games = gameAppRepository.findByIdIn(counts.map(GameReportCount::gameAppId).getContent())
                .stream()
                .collect(Collectors.toMap(GameApp::getId, Function.identity()));

        return counts.map(count -> new ReportedGameDto(
                new GameAppDto(games.get(count.gameAppId())), count.reportCount(), count.lastReportedAt()));
    }

    /** 한 게임의 처리되지 않은 신고. 최근에 신고한 순 */
    @Transactional(readOnly = true)
    public Page<GameReportDto> findReports(long gameAppId, int page, int pageSize) {
        return gameReportRepository.findUnresolved(gameAppId, PageRequest.of(page - 1, pageSize));
    }

    /**
     * 게임의 신고를 처리됨으로 넘긴다.
     *
     * @param seenUntil 운영자가 본 신고 중 가장 나중 것의 reportedAt. 그 뒤에 들어오거나 고친 신고는 보지 못한 것이라 남긴다
     * @return 남은 신고 수
     */
    @Transactional
    public long resolve(long gameAppId, LocalDateTime seenUntil) {
        gameAppRepository.findWithLockById(gameAppId).orElseThrow();
        gameReportRepository.resolveUntil(gameAppId, seenUntil, LocalDateTime.now());
        return gameReportRepository.countByGameAppIdAndResolvedAtIsNull(gameAppId);
    }
}
