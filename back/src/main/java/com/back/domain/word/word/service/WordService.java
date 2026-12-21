package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Word 엔티티를 찾고 저장하는 서비스.
 * 사전 조회(DictionaryService)는 "사전에 있는가"만 답하고, 그 결과를 DB의 Word로 바꾸는 일은 여기서 한다.
 */
@Service
@RequiredArgsConstructor // final 필드를 받는 생성자를 만들어 준다 (생성자 주입)
public class WordService {
    private final WordRepository wordRepository;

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
                .orElseGet(() -> wordRepository.save(
                        new Word(entry.dictionaryCode(), entry.name(), entry.meaning(), entry.partOfSpeech(), entry.category(), entry.specialty())
                ));
    }
}
