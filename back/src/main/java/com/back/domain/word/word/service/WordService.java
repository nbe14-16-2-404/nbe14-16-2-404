package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Word 엔티티를 찾고 저장하는 서비스.
 * 사전 조회(DictionaryService)는 "사전에 있는가"만 답하고, 그 결과를 DB의 Word로 바꾸는 일은 여기서 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor // final 필드를 받는 생성자를 만들어 준다 (생성자 주입)
public class WordService {
    private final WordRepository wordRepository;
    private final DictionaryService dictionaryService;

    /**
     * 검색어가 이름에 들어 있는 단어를 찾는다. page는 1부터 센다.
     * <p>
     * DB에 저장된 단어에서 찾는다. 다만 DB에는 지금까지 대전에 나온 단어만 있어서, 그대로 두면 처음 찾는 단어는 결과가 없다.
     * 그래서 검색어 자체가 사전에 있는 명사면 먼저 DB에 저장해 둔다. 저장해야 id가 생겨서 단어장에 추가할 수 있다.
     * <p>
     * 일부러 @Transactional을 붙이지 않았다. 사전 조회는 외부 HTTP 호출이라, 트랜잭션으로 묶으면 응답을 기다리는 동안
     * DB 연결을 붙잡는다. 저장과 조회는 리포지토리 메서드가 각자 짧은 트랜잭션으로 처리한다.
     * <p>
     * 사전 서버에 문제가 있어도 실패하지 않고 DB에 있는 단어로만 검색한다. 사전 조회는 결과를 늘려 주는 보조 단계일 뿐이라,
     * 그 때문에 DB에 이미 있는 단어까지 못 보여 줄 이유가 없다.
     * (단어 제출은 다르다. 사전 확인 없이는 단어를 받을 수 없으므로 503-1을 그대로 내보낸다.)
     *
     * @param rawKw    사용자가 입력한 검색어. 앞뒤 공백은 여기서 지운다.
     * @param page     쪽 번호 (1부터)
     * @param pageSize 한 쪽의 단어 수
     * @return 검색어와 똑같은 단어가 맨 앞에 오는 검색 결과. 없으면 빈 쪽.
     */
    public Page<Word> search(String rawKw, int page, int pageSize) {
        String kw = rawKw.strip();
        Pageable pageable = PageRequest.of(page - 1, pageSize);

        // 저장된 단어는 모두 한글 음절로만 되어 있다. 한글이 아닌 검색어는 결과가 있을 수 없으므로 조회하지 않는다.
        // LIKE에서 특별한 뜻을 가진 %와 _도 여기서 걸러진다. (걸러지지 않으면 "%" 검색에 모든 단어가 나온다)
        if (!WordRuleValidator.isHangulSyllables(kw)) {
            return Page.empty(pageable);
        }

        // 한 글자는 끝말잇기 단어가 될 수 없어 저장하지 않는다. 사전 호출도 아낀다.
        if (kw.length() >= WordRuleValidator.MIN_LENGTH) {
            try {
                // 같은 클래스 안의 호출이라 스프링 프록시를 거치지 않아, findOrCreate의 @Transactional은 여기서 걸리지 않는다.
                // 그래도 괜찮다: 조회 한 번과 저장 한 번을 리포지토리가 각자 트랜잭션으로 처리한다. (동시 저장 충돌은 WORD-59에서 다룬다)
                // 실제 사전(StdictDictionaryService)은 findNoun 안에서 이미 저장하므로 이 호출은 조회만 한다.
                // 가짜 사전(FakeDictionaryService)은 저장하지 않으므로, 구현과 상관없이 저장되게 하려고 이 호출을 둔다.
                dictionaryService.findNoun(kw).ifPresent(this::findOrCreate);
            } catch (ServiceException e) {
                // 사전이 던지는 ServiceException은 장애(503-1)뿐이다. 다른 코드가 오면 예상 밖이므로 그대로 올린다.
                if (!"503-1".equals(e.getRsData().resultCode())) throw e;

                // 사용자에게는 정상 응답이 나가므로, 운영 중에 사전 장애를 알아챌 단서는 이 로그뿐이다. 그래서 메시지를 함께 남긴다.
                // 자세한 원인(예외 종류)은 StdictDictionaryService가 503-1을 만들 때 이미 기록하므로 스택 트레이스는 넣지 않는다.
                // 메시지는 "503-1 : 사전 서비스에 연결할 수 없습니다..."라서 사전 API 키가 들어가지 않는다.
                log.warn("사전 조회에 실패해 DB에 있는 단어로만 검색합니다: {}", e.getMessage());
            }
        }

        return wordRepository.search(kw, pageable);
    }

    /**
     * 단어가 사전에 있는 명사면 DB의 Word로 돌려준다. (DB에 없으면 저장한다)
     * 사전 조회가 외부 HTTP 호출이라 트랜잭션 밖에서 부른다. 사전 장애면 503-1.
     *
     * @param name 찾을 단어. 앞뒤 공백을 지운 값을 넘긴다.
     */
    public Optional<Word> findNoun(String name) {
        // 끝말잇기 단어가 될 수 없는 입력은 사전 호출을 아끼려고 먼저 거른다. (search와 같은 기준)
        if (!canBeNoun(name)) return Optional.empty();

        return dictionaryService.findNoun(name).map(this::findOrCreate);
    }

    /**
     * 그 글자로 시작하는 명사 중 끝말잇기 단어가 될 수 있는 것(두 글자 이상의 한글). v1 봇(BotWordSelector)과 같은 기준이다.
     * DB에 그 글자로 시작하는 단어가 충분히 있으면 DB에서만 찾고, 모자라면 사전 API에서 받아 저장한다.
     * 사전 조회가 외부 HTTP 호출이라 트랜잭션 밖에서 부른다. 사전 장애면 503-1.
     */
    public List<DictionaryEntry> findNounsStartingWith(char firstChar) {
        return dictionaryService.findNounsStartingWith(firstChar).stream()
                .filter(entry -> canBeNoun(entry.name()))
                .toList();
    }

    /** DB에 이미 저장된, 그 글자로 시작하는 단어 중 끝말잇기 단어가 될 수 있는 것의 글자. 사전 API는 부르지 않는다. */
    public List<String> findSavedNounNamesStartingWith(char firstChar) {
        return wordRepository.findByFirstChar(String.valueOf(firstChar)).stream()
                .map(Word::getName)
                .filter(WordService::canBeNoun)
                .distinct()
                .toList();
    }

    /** 끝말잇기 단어가 될 수 있는 모양인지(두 글자 이상의 한글). 아니면 사전을 부를 필요도 없다. */
    public static boolean canBeNoun(String name) {
        return name.length() >= WordRuleValidator.MIN_LENGTH && WordRuleValidator.isHangulSyllables(name);
    }

    /** DB에 이미 저장된 단어를 찾는다. 사전 API는 부르지 않는다. */
    public Optional<Word> findSaved(String name) {
        return wordRepository.findFirstByNameOrderByIdAsc(name);
    }

    /**
     * 사전 항목에 해당하는 Word를 돌려준다. DB에 없으면 새로 저장한다.
     * 같은 단어가 여러 대전에서 쓰여도 Word 행은 하나만 두기 위해서다. (단어장과 턴이 같은 Word를 가리킨다)
     * <p>
     * 이름이 아니라 사전 고유 번호로 찾는다. 글자가 같은 다른 뜻의 단어(동음이의어)는 서로 다른 Word다.
     *
     * @param entry 사전에서 찾은 항목
     * @return 이미 있던 Word, 또는 방금 저장한 Word
     */
    @Transactional
    public Word findOrCreate(DictionaryEntry entry) {
        return wordRepository.findByDictionaryCode(entry.dictionaryCode())
                // orElse가 아니라 orElseGet을 쓴다. orElse는 값이 있어도 인자를 먼저 계산해서, 있는 단어도 매번 저장을 시도한다.
                .orElseGet(() -> wordRepository.save(entry.toWord()));
    }
}
