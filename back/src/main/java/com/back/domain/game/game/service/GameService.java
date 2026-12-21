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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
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
    // 서버 오류로 제출이 취소된 뒤, 새 트랜잭션으로 턴 시간을 다시 잡을 때 프록시를 거쳐 부르기 위해 자기 자신을 받는다.
    // (같은 객체 안에서 this로 부르면 @Transactional이 적용되지 않는다)
    @Lazy
    @Autowired
    private GameService self;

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

        GameTurn turn = gameTurnRepository.save(new GameTurn(game, word, turnNumber, playerType));

        // 봇이 답하면 사용자의 다음 턴이 시작된다. 봇이 오래 걸려도 사용자 시간은 여기서부터 흐르므로 손해가 없다.
        if (playerType == PlayerType.BOT) {
            game.restartTurn();
        }

        return turn;
    }

    // 단어 제출 전에 부른다. 제한 시간(+여유 시간)이 지났으면 400-7로 거절한다.
    // 여기서 대전을 끝내지 않는 이유: 예외를 던지면 트랜잭션이 롤백되어 끝낸 것도 함께 취소된다.
    // 대전을 시간 초과 패배로 끝내는 일은 timeout API(timeout 메서드)가 한다. 화면은 400-7을 받으면 timeout API를 부른다.
    public void checkSubmitTime(Game game) {
        // 끝난 대전은 여기서 막지 않는다. 규칙 검증이 400-6(이미 끝난 대전)으로 알려 준다.
        if (game.isFinished()) return;

        if (game.isTooLateToSubmit(LocalDateTime.now())) {
            throw new ServiceException("400-7", "제한 시간이 지났습니다.");
        }
    }

    // 시간 초과: 제한 시간이 지났으면 사용자 패배로 끝낸다. 끝냈으면 true, 아직 시간이 남았으면 false (대전은 그대로)
    // 화면의 타이머는 보여 주기용이므로, 끝낼지는 항상 서버 시각으로 다시 판정한다. 이미 끝난 대전이면 400-6
    // 단어 제출은 여유 시간(2초)까지 받지만, 여기서는 여유 시간 없이 20초에 끝낸다.
    // 그래서 20~22초 사이에 다른 탭이나 새로고침한 화면이 timeout을 먼저 보내면, 그 뒤에 도착한 제출은 400-6으로 막힌다.
    // 여유 시간은 timeout보다 제출이 먼저 도착한 경우에만 효과가 있다.
    // timeout에도 여유 시간을 두지 않는 이유: 화면은 0초에 timeout을 보내는데, 서버가 22초까지 "아직 남음"으로 답하면
    // 화면이 그 2초 동안 요청을 되풀이하게 되기 때문이다.
    @Transactional
    public boolean timeout(Game game) {
        if (game.isFinished()) {
            throw new ServiceException("400-6", "이미 끝난 대전입니다.");
        }

        if (!game.isTurnTimeOver(LocalDateTime.now())) return false;

        finish(game, GameResult.LOSE, GameEndReason.TIMEOUT);

        return true;
    }

    // 단어 제출이 서버 쪽 오류(사전 서버 장애 등)로 취소될 때 부른다. 취소가 끝난 뒤 이번 턴 시간을 처음부터 다시 잰다.
    // 사용자 잘못이 아닌데 시간이 계속 흘러 시간 초과로 지지 않게 하기 위함이다.
    // 제출 트랜잭션이 롤백되면 같이 취소되므로, 롤백이 끝나고 대전 행 잠금이 풀린 뒤(afterCompletion) 새 트랜잭션에서 저장한다.
    // 규칙 위반(400-x)에는 부르지 않는다. 틀린 단어를 계속 내서 시간을 늘리는 것을 막기 위함이다.
    public void restartTurnAfterRollback(long gameId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            self.restartTurnInNewTransaction(gameId);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    self.restartTurnInNewTransaction(gameId);
                }
            }
        });
    }

    // restartTurnAfterRollback 전용. 진행 중인 대전만 시간을 다시 잡는다.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void restartTurnInNewTransaction(long gameId) {
        gameRepository.findById(gameId)
                .filter(game -> !game.isFinished())
                .ifPresent(Game::restartTurn);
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
