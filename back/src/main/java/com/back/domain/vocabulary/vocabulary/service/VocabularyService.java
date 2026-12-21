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
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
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
    @Transactional(readOnly = true)
    public Page<Vocabulary> findPage(long memberId, Boolean isMemorized, String kw, int page, int pageSize) {
        // 검색어가 없으면 null이 아니라 빈 문자열을 넘긴다. like '%%'는 모든 단어와 맞는다. (VocabularyRepository.findPage 참고)
        String normalizedKw = (kw == null || kw.isBlank()) ? "" : kw.trim();

        return vocabularyRepository.findPage(
                memberId,
                isMemorized,
                normalizedKw,
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Direction.DESC, "id"))
        );
    }

    /**
     * 주어진 단어 중 회원의 단어장에 있는 단어의 ID를 돌려준다. ③ 대전·④ 결과 화면에서 "저장됨"을 처음부터 표시할 때 쓴다.
     */
    @Transactional(readOnly = true)
    public List<Long> findSavedWordIds(long memberId, Collection<Long> wordIds) {
        if (wordIds.isEmpty()) return List.of();

        return vocabularyRepository.findSavedWordIds(memberId, wordIds);
    }

    /**
     * 단어를 단어장에 추가한다. 없는 단어면 404-1, 이미 있으면 409-2.
     * <p>
     * 주의: 동시 요청이 겹쳐 DB 유니크 제약에서 409-2가 나면, 그때는 이미 트랜잭션이 롤백 전용으로 바뀌어 있다.
     * 호출하는 쪽이 같은 트랜잭션 안에서 이 409-2를 잡고 계속 진행하면 커밋할 때 UnexpectedRollbackException이 난다.
     * 중복을 무시하고 싶다면 409-2를 잡아 넘기지 말고, 호출 전에 이미 있는지 먼저 확인한다.
     */
    @Transactional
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

    @Transactional(readOnly = true)
    public Optional<Vocabulary> findById(long id) {
        return vocabularyRepository.findById(id);
    }

    // 변경 감지로 저장되므로 트랜잭션 안에서 실행되어야 한다.
    @Transactional
    public void modifyMemorized(Vocabulary vocabulary, boolean isMemorized) {
        vocabulary.modifyMemorized(isMemorized);
    }

    @Transactional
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
