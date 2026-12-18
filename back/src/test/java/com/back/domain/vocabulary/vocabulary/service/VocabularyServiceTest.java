package com.back.domain.vocabulary.vocabulary.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import com.back.domain.vocabulary.vocabulary.repository.VocabularyRepository;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
public class VocabularyServiceTest {
    @Autowired
    private MemberService memberService;
    @Autowired
    private WordRepository wordRepository;
    @MockitoSpyBean
    private VocabularyRepository vocabularyRepository;
    @Autowired
    private VocabularyService vocabularyService;

    @Test
    @DisplayName("같은 회원·단어를 두 번 저장할 때 나는 DB 예외는 단어장 중복으로 판별한다")
    void t1() {
        Member user1 = memberService.findByUsername("user1").get();
        Word apple = wordRepository.save(new Word("TEST-사과", "사과", "사과나무의 열매.", "명사"));
        vocabularyRepository.saveAndFlush(new Vocabulary(user1, apple));

        // 서비스의 사전 중복 확인을 건너뛰고 바로 저장해, 동시 요청이 겹친 상황과 같은 DB 예외를 만든다.
        DataIntegrityViolationException e = catchThrowableOfType(
                DataIntegrityViolationException.class,
                () -> vocabularyRepository.saveAndFlush(new Vocabulary(user1, apple))
        );

        assertThat(e).isNotNull();
        assertThat(VocabularyService.isMemberWordUniqueViolation(e)).isTrue();
    }

    @Test
    @DisplayName("단어장 유니크 제약과 상관없는 무결성 예외는 단어장 중복으로 보지 않는다")
    void t2() {
        DataIntegrityViolationException otherConstraint = new DataIntegrityViolationException(
                "다른 제약 위반",
                new ConstraintViolationException("다른 제약 위반", new SQLException(), "uk_word_dictionary_code")
        );
        DataIntegrityViolationException noConstraintName = new DataIntegrityViolationException("NOT NULL 위반");

        assertThat(VocabularyService.isMemberWordUniqueViolation(otherConstraint)).isFalse();
        assertThat(VocabularyService.isMemberWordUniqueViolation(noConstraintName)).isFalse();
    }

    @Test
    @DisplayName("단어장 추가, 사전 중복 확인을 통과했어도 DB 유니크 제약에 걸리면 409-2")
    void t3() {
        Member user1 = memberService.findByUsername("user1").get();
        Word apple = wordRepository.save(new Word("TEST-사과", "사과", "사과나무의 열매.", "명사"));
        vocabularyRepository.saveAndFlush(new Vocabulary(user1, apple));

        // 동시에 들어온 두 요청이 모두 사전 확인을 통과한 상황을 만든다.
        doReturn(false).when(vocabularyRepository).existsByMemberIdAndWordId(anyLong(), anyLong());

        ServiceException e = catchThrowableOfType(
                ServiceException.class,
                () -> vocabularyService.add(user1, apple.getId())
        );

        assertThat(e).isNotNull();
        assertThat(e.getRsData().resultCode()).isEqualTo("409-2");
    }
}
