package com.back.domain.word.word.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameDifficulty;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.repository.WordRepository;
import com.back.standard.util.DueumRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 봇이 낼 단어를 고르는 클래스.
 * 고른 단어를 턴으로 저장하지는 않는다. 저장은 호출하는 쪽 (단어 제출) 이 한다.
 * 고른 단어가 없으면 대전을 사용자 승리로 끝내는 것까지는 여기서 한다.
 * <p>
 * 두 단계로 나눈다: 사전에서 후보 받기(fetchCandidates, 트랜잭션 밖)와 후보 중 고르기(selectOrFinish, 트랜잭션 안).
 * 사전 조회는 외부 HTTP 호출이라, 트랜잭션 안에서 부르면 응답을 기다리는 동안 DB 연결과 대전 행 잠금을 붙잡는다. (WORD-59)
 * 봇이 이어야 할 글자는 사용자 단어의 끝 글자라서, 사용자 단어만 알면 턴을 저장하기 전에 후보를 미리 받을 수 있다.
 */
@Service
@RequiredArgsConstructor
public class BotWordSelector {
    private final DictionaryService dictionaryService;
    private final GameService gameService;
    private final WordRepository wordRepository;

    /**
     * 주어진 글자 뒤에 이을 수 있는 봇 후보를 사전에서 받는다. 대전과 상관없는 조건(글자 수, 한글 음절)만 걸러 둔다.
     * <p>
     * 트랜잭션 밖에서 불러야 한다. 그래서 @Transactional을 붙이지 않는다.
     *
     * @param lastChar 앞 단어(사용자 단어)의 끝 글자
     * @return 봇이 낼 수 있는 후보. 이미 쓴 단어인지는 아직 거르지 않았다. 없으면 빈 리스트.
     * @throws com.back.global.exception.ServiceException 사전 서버 장애면 503-1
     */
    public List<DictionaryEntry> fetchCandidates(char lastChar) {
        // 두음법칙으로 허용되는 글자까지 후보에 넣는다. (예: "리"로 끝난 단어 뒤에 "이"로 시작하는 단어도 후보)
        // 사용자에게 허용한 규칙을 봇도 똑같이 적용.
        return DueumRule.allowedFirstChars(lastChar).stream()
                .flatMap(firstChar -> dictionaryService.findNounsStartingWith(firstChar).stream())
                // 실제 사전에는 한 글자 명사도 있다. 사용자에게 막은 단어를 봇이 내면 안 되므로, 봇도 최소 글자 수 규칙을 지킨다.
                .filter(entry -> entry.name().length() >= WordRuleValidator.MIN_LENGTH)
                // 사용자에게 적용하는 400-5(한글 음절만 허용)도 봇이 지킨다.
                // 실제 사전 표제어에는 "사과-나무"처럼 기호가 섞인 항목이 있을 수 있다.
                .filter(entry -> WordRuleValidator.isHangulSyllables(entry.name()))
                .toList();
    }

    /**
     * 미리 받은 후보(fetchCandidates) 중에서 마지막 단어에 맞춰 낼 단어를 고른다.
     * 고를 단어가 없으면 DB에 저장된 단어를 한 번 더 확인하고, 그래도 없으면 대전을 사용자 승리로 끝낸다.
     * 사전을 부르지 않고 DB만 본다.
     * <p>
     * 대전 종료는 변경 감지로 저장되므로, 호출하는 쪽은 대전을 조회한 트랜잭션 안에서 이 메서드를 불러야 한다.
     *
     * @param game       봇이 단어를 내는 대전. 사용자의 턴이 하나 이상 있어야 한다.
     * @param candidates fetchCandidates로 받은 후보. 마지막 단어 뒤에 이을 수 없는 후보는 여기서 다시 거른다.
     * @return 봇이 낼 단어의 사전 항목. 이을 단어가 없어 대전을 끝냈으면 빈 Optional.
     * @throws IllegalStateException 이미 끝난 대전이거나, 아직 턴이 없는 대전이면 (사용자가 먼저 내는 규칙)
     */
    // 호출하는 쪽에 트랜잭션이 있으면 거기에 참여한다. 마지막 턴의 단어를 꺼낼 때 지연 로딩이 일어나므로 트랜잭션이 필요하다.
    @Transactional
    public Optional<DictionaryEntry> selectOrFinish(Game game, List<DictionaryEntry> candidates) {
        // 끝난 대전에서 부른 것은 호출 순서 실수다. 여기서 막지 않으면 후보가 있을 때는 단어가 나오고
        // 없을 때는 finish에서 400-6이 나서, 같은 잘못인데 결과가 후보 유무에 따라 달라진다.
        if (game.isFinished()) {
            throw new IllegalStateException("이미 끝난 대전에서는 봇이 단어를 고를 수 없습니다.");
        }

        // 사용자 입력 탓이 아니라 호출 순서가 틀린 경우라, 400 응답용 ServiceException 이 아닌 IllegalStateException 으로 낸다.
        GameTurn lastTurn = gameService.findLastTurn(game).orElseThrow(() -> new IllegalStateException("턴이 없는 대전에서는 봇이 단어를 고를 수 없습니다."));

        char lastChar = lastTurn.getWord().getLastChar().charAt(0);

        // 후보마다 db에 묻지 않도록 쓴 단어를 한 번에 가져온다.
        Set<String> usedNames = gameService.findUsedWordNames(game);

        candidates = candidates.stream()
                // 후보는 호출하는 쪽이 미리 받아 넘긴다. 다른 글자로 받은 후보가 섞여 와도 규칙에 어긋난 단어를 내지 않게 다시 거른다.
                .filter(entry -> DueumRule.canFollow(lastChar, entry.name().charAt(0)))
                .filter(entry -> !usedNames.contains(entry.name())) // 사용된 단어는 제외
                .toList();

        if (candidates.isEmpty()) {
            // 대전을 끝내기 전에 DB를 한 번 더 본다. 넘겨받은 후보는 잠그기 전에 받은 것이라,
            // 그사이 다른 대전이나 단어 검색이 이 글자로 시작하는 단어를 저장했을 수 있다.
            // 그 단어를 놓치고 끝내면 봇이 이을 수 있었는데도 사용자 승리로 확정되어 전적·랭킹까지 틀어진다.
            // 사전(HTTP)이 아니라 DB만 보므로 트랜잭션 안에서 불러도 된다. 지는 경우에만 보므로 평소 제출에는 쿼리가 늘지 않는다.
            candidates = findSavedCandidates(lastChar).stream()
                    .filter(entry -> !usedNames.contains(entry.name()))
                    .toList();
        }

        if (candidates.isEmpty()) {
            gameService.finish(game, GameResult.WIN, GameEndReason.NO_WORD);

            return Optional.empty();
        }

        // 쉬움 난이도면 쉬운 단어 중에서만 고른다.
        // 쉬운 단어가 없으면 낯선 단어(인명, 방언·옛말 따위를 가리키는 항목)만 뺀 후보에서 고른다. (WORD-73)
        // 범주를 모르는 단어뿐인 글자에서는 쉬운 단어가 하나도 없는데, 그때 인명까지 섞여 나오는 것을 막는다.
        // 그것도 없으면 후보 전체에서 고른다. 이을 단어가 있는데도 봇이 지는 것은 난이도와 상관없이 막는다.
        if (game.getDifficulty() == GameDifficulty.EASY) {
            List<DictionaryEntry> easyCandidates = candidates.stream()
                    .filter(DictionaryEntry::isEasy)
                    .toList();

            if (easyCandidates.isEmpty()) {
                easyCandidates = candidates.stream()
                        .filter(entry -> !entry.isObscure())
                        .toList();
            }

            if (!easyCandidates.isEmpty()) {
                candidates = easyCandidates;
            }
        }

        // 항상 첫 후보를 내면 매번 같은 판이 되므로 랜덤하게 고른다.
        // ThreadLocalRandom 은 요청 스레드마다 따로 써서, 여러 요청이 동시에 와도 서로 기다리지 않는다.
        return Optional.of(candidates.get(ThreadLocalRandom.current().nextInt(candidates.size())));
    }

    /**
     * 주어진 글자 뒤에 이을 수 있는, 이미 DB에 저장된 단어. 사전은 부르지 않는다.
     * fetchCandidates와 같은 조건(두음법칙 글자, 두 글자 이상, 한글 음절)으로 거른다.
     */
    private List<DictionaryEntry> findSavedCandidates(char lastChar) {
        return DueumRule.allowedFirstChars(lastChar).stream()
                .flatMap(firstChar -> wordRepository.findByFirstChar(String.valueOf(firstChar)).stream())
                .map(DictionaryEntry::from)
                .filter(entry -> entry.name().length() >= WordRuleValidator.MIN_LENGTH)
                .filter(entry -> WordRuleValidator.isHangulSyllables(entry.name()))
                .toList();
    }
}
