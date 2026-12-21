package com.back.domain.game.game.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameDifficulty;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class GameService {
    private final GameRepository gameRepository;
    private final GameTurnRepository gameTurnRepository;
    private final EntityManager entityManager;

    // 한 계정당 진행 중인 대전은 하나만 둔다: 진행 중인 대전이 있으면 기권패로 끝내고 새 대전을 만든다.
    @Transactional
    public Game startForMember(Member member) {
        return startForMember(member, GameDifficulty.HARD);
    }

    @Transactional
    public Game startForMember(Member member, GameDifficulty difficulty) {
        // 같은 회원의 대전 시작이 동시에 오면(더블클릭, 탭 두 개) 진행 중인 대전이 두 개 생길 수 있다.
        // 회원 행을 잠가서 두 번째 요청은 첫 번째가 끝난 뒤 그 대전을 기권패로 정리하고 새 대전을 만들게 한다.
        Member lockedMember = entityManager.find(Member.class, member.getId(), LockModeType.PESSIMISTIC_WRITE);

        // 진행 중인 대전도 잠그고 읽는다. 같은 대전을 단어 제출·기권이 먼저 끝냈다면, 잠금을 기다린 뒤 끝난 상태를 보게 되므로 건너뛴다.
        gameRepository.findWithLockByMemberAndStatus(lockedMember, GameStatus.IN_PROGRESS).stream()
                .filter(game -> !game.isFinished())
                .forEach(this::surrender);

        return gameRepository.save(Game.ofMember(lockedMember, difficulty));
    }

    @Transactional
    public Game startForGuest(String guestToken) {
        return startForGuest(guestToken, null);
    }

    // 게스트는 새 대전마다 guestToken을 새로 받으므로, 이전 쿠키(previousGuestToken)의 진행 중인 대전을 기권패로 끝낸다.
    // 게스트는 잠글 회원 행이 없어 대전 시작끼리의 동시 요청은 막지 않는다. 동시에 두 번 시작하면 쿠키를 잃은 대전이 진행 중으로 남지만,
    // 아무도 접근할 수 없고 게스트 대전은 전적·랭킹에 들어가지 않아 피해가 없다.
    @Transactional
    public Game startForGuest(String guestToken, String previousGuestToken) {
        return startForGuest(guestToken, previousGuestToken, GameDifficulty.HARD);
    }

    @Transactional
    public Game startForGuest(String guestToken, String previousGuestToken, GameDifficulty difficulty) {
        if (previousGuestToken != null) {
            gameRepository.findWithLockByGuestTokenAndStatus(previousGuestToken, GameStatus.IN_PROGRESS).stream()
                    .filter(game -> !game.isFinished())
                    .forEach(this::surrender);
        }

        return gameRepository.save(Game.ofGuest(guestToken, difficulty));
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

    // 대전을 바꾸는 요청(기권, 단어 제출)용: 주인을 먼저 확인한 뒤 대전 행을 잠그고 최신 상태로 다시 읽는다. 대전이 없으면 404-1, 주인이 아니면 403-2
    // 주인 확인을 잠금보다 먼저 하는 이유: 주인이 아닌 요청이 남의 대전 행을 잠가 주인의 요청을 기다리게 만들지 못하게 하기 위함
    // (주인 정보인 member·guestToken은 바뀌지 않으므로 잠그기 전에 확인해도 결과가 같다).
    // 같은 대전에 기권·종료·턴 저장이 동시에 와도 차례로 처리되므로, 두 번째 요청은 바뀐 상태(예: 이미 끝남 → 400-6)를 보게 된다.
    // 잠금은 트랜잭션이 끝날 때 풀리므로 트랜잭션 안에서 호출한다.
    @Transactional
    public Game findOwnedByIdForUpdate(long id, Member actor, String guestToken) {
        Game game = findOwnedById(id, actor, guestToken);

        // 이미 읽어 둔 객체는 다시 조회해도 값이 갱신되지 않으므로, refresh로 잠금과 함께 최신 상태를 다시 읽는다.
        // refresh는 아직 DB에 반영하지 않은 변경을 덮어쓰므로, 먼저 flush한다.
        entityManager.flush();
        entityManager.refresh(game, LockModeType.PESSIMISTIC_WRITE);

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

    // 이 대전에서 쓴 단어의 글자 모음. 후보 여러 개를 한 번에 걸러야 할 때(봇) 쓴다.
    // Set 으로 바꿔주는 이유: contains 메서드가 List보다 Set에서 훨씬 빠르다. (List는 O(n), Set은 O(1))
    public Set<String> findUsedWordNames(Game game) {
        return new HashSet<>(gameTurnRepository.findWordNamesByGame(game));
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
