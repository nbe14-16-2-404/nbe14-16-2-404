package com.back.domain.vocabulary.vocabulary.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import com.back.domain.vocabulary.vocabulary.repository.VocabularyRepository;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class VocabularyService {
    private final VocabularyRepository vocabularyRepository;
    private final WordRepository wordRepository;

    /**
     * 회원의 단어장 목록을 최근 저장 순으로 조회한다. page는 1부터 센다.
     */
    public Page<Vocabulary> findPage(long memberId, Boolean isMemorized, String kw, int page, int pageSize) {
        String normalizedKw = (kw == null || kw.isBlank()) ? null : kw.trim();

        return vocabularyRepository.findPage(
                memberId,
                isMemorized,
                normalizedKw,
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "id"))
        );
    }

    /**
     * 단어를 단어장에 추가한다. 없는 단어면 404-1, 이미 있으면 409-2.
     */
    public Vocabulary add(Member member, long wordId) {
        Word word = wordRepository.findById(wordId).get();

        if (vocabularyRepository.existsByMemberIdAndWordId(member.getId(), wordId))
            throw alreadyExists(word);

        try {
            // 동시에 같은 단어를 두 번 추가하면 위 확인을 둘 다 통과할 수 있어, DB 유니크 제약을 최종 방어선으로 둔다.
            return vocabularyRepository.saveAndFlush(new Vocabulary(member, word));
        } catch (DataIntegrityViolationException e) {
            // 같은 회원·단어 유니크 제약 위반일 때만 409-2로 바꾸고, 다른 무결성 오류는 그대로 올린다.
            if (isMemberWordUniqueViolation(e)) throw alreadyExists(word);
            throw e;
        }
    }

    public Optional<Vocabulary> findById(long id) {
        return vocabularyRepository.findById(id);
    }

    public void modifyMemorized(Vocabulary vocabulary, boolean isMemorized) {
        vocabulary.modifyMemorized(isMemorized);
    }

    public void delete(Vocabulary vocabulary) {
        vocabularyRepository.delete(vocabulary);
    }

    /**
     * 예외 원인 중에 (member_id, word_id) 유니크 제약 위반이 있는지 확인한다.
     * DB마다 제약 이름 표기가 달라(H2는 대문자와 인덱스 정보를 덧붙임) 대소문자 무시 포함 여부로 본다.
     */
    static boolean isMemberWordUniqueViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve
                    && cve.getConstraintName() != null
                    && cve.getConstraintName().toLowerCase(Locale.ROOT).contains(Vocabulary.UK_MEMBER_WORD))
                return true;
        }

        return false;
    }

    private ServiceException alreadyExists(Word word) {
        return new ServiceException("409-2", "'%s'은(는) 이미 단어장에 있습니다.".formatted(word.getName()));
    }
}
