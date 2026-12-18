package com.back.domain.game.game.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.game.gameTurn.repository.GameTurnRepository;
import com.back.domain.member.member.entity.Member;
import com.back.domain.word.word.entity.Word;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class GameService {
    private final GameRepository gameRepository;
    private final GameTurnRepository gameTurnRepository;

    // 한 계정당 진행 중인 대전은 하나만 둔다: 진행 중인 대전이 있으면 기권패로 끝내고 새 대전을 만든다.
    @Transactional
    public Game startForMember(Member member) {
        gameRepository.findByMemberAndStatus(member, GameStatus.IN_PROGRESS)
                .forEach(this::surrender);

        return gameRepository.save(Game.ofMember(member));
    }

    @Transactional
    public Game startForGuest(String guestToken) {
        return startForGuest(guestToken, null);
    }

    // 게스트는 새 대전마다 guestToken을 새로 받으므로, 이전 쿠키(previousGuestToken)의 진행 중인 대전을 기권패로 끝낸다.
    @Transactional
    public Game startForGuest(String guestToken, String previousGuestToken) {
        if (previousGuestToken != null) {
            gameRepository.findByGuestTokenAndStatus(previousGuestToken, GameStatus.IN_PROGRESS)
                    .forEach(this::surrender);
        }

        return gameRepository.save(Game.ofGuest(guestToken));
    }

    public Optional<Game> findById(long id) {
        return gameRepository.findById(id);
    }

    // 대전 주인 확인: 회원 대전은 회원 id가, 게스트 대전은 guestToken이 같아야 한다. 아니면 403-2
    public void checkOwner(Game game, Member actor, String guestToken) {
        if (game.isGuest()) {
            if (guestToken == null || !guestToken.equals(game.getGuestToken())) {
                throw new ServiceException("403-2", "본인의 대전이 아닙니다.");
            }

            return;
        }

        if (actor == null || actor.getId() != game.getMember().getId()) {
            throw new ServiceException("403-2", "본인의 대전이 아닙니다.");
        }
    }

    // 대전을 찾고 주인까지 확인한다. 대전이 없으면 404-1, 주인이 아니면 403-2
    public Game findOwnedById(long id, Member actor, String guestToken) {
        Game game = findById(id)
                .orElseThrow(() -> new ServiceException("404-1", "존재하지 않는 대전입니다."));

        checkOwner(game, actor, guestToken);

        return game;
    }

    // 턴을 저장한다. 턴 번호는 이 대전의 기존 턴 수 + 1로 매긴다. (규칙 검증은 호출하는 쪽에서 먼저 한다)
    @Transactional
    public GameTurn addTurn(Game game, Word word, PlayerType playerType) {
        int turnNumber = (int) gameTurnRepository.countByGame(game) + 1;

        return gameTurnRepository.save(new GameTurn(game, word, turnNumber, playerType));
    }

    // 지금까지의 턴 (turnNumber 오름차순)
    public List<GameTurn> findTurns(Game game) {
        return gameTurnRepository.findByGameOrderByTurnNumberAsc(game);
    }

    // 마지막 턴. 아직 턴이 없으면 비어 있다.
    public Optional<GameTurn> findLastTurn(Game game) {
        return gameTurnRepository.findTopByGameOrderByTurnNumberDesc(game);
    }

    // 이 대전에서 이미 쓴 단어인지
    public boolean isWordUsed(Game game, Word word) {
        return gameTurnRepository.existsByGameAndWord(game, word);
    }

    // 이 대전에서 이미 쓴 글자인지. 글자가 같은 다른 뜻의 단어(동음이의어)도 중복으로 본다. (규칙 400-3 검사용)
    public boolean isWordNameUsed(Game game, String name) {
        return gameTurnRepository.existsByGameAndWord_Name(game, name);
    }

    // 대전을 끝낸다. 변경 감지로 저장되므로 트랜잭션 안에서 호출한다. 이미 끝난 대전이면 400-6
    // (예: 봇이 단어를 잇지 못하면 finish(game, GameResult.WIN, GameEndReason.NO_WORD))
    @Transactional
    public void finish(Game game, GameResult result, GameEndReason endReason) {
        game.finish(result, endReason);
    }

    // 기권: 사용자 패배로 끝낸다.
    @Transactional
    public void surrender(Game game) {
        finish(game, GameResult.LOSE, GameEndReason.SURRENDER);
    }
}
