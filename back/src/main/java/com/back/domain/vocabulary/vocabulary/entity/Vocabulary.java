package com.back.domain.vocabulary.vocabulary.entity;

import com.back.domain.member.member.entity.Member;
import com.back.domain.word.word.entity.Word;
import com.back.global.exception.ServiceException;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 회원의 단어장 항목. 한 회원은 같은 단어를 한 번만 저장할 수 있다.
 */
@Entity
@Table(
        uniqueConstraints = @UniqueConstraint(
                name = Vocabulary.UK_MEMBER_WORD,
                columnNames = {"member_id", "word_id"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Vocabulary extends BaseEntity {
    /** (member_id, word_id) 유니크 제약 이름. 중복 저장 예외를 구분할 때도 쓴다. */
    public static final String UK_MEMBER_WORD = "uk_vocabulary_member_word";

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "member_id")
    private Member member;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "word_id")
    private Word word;

    @Column(nullable = false)
    private boolean isMemorized;

    public Vocabulary(Member member, Word word) {
        this.member = member;
        this.word = word;
        this.isMemorized = false;
    }

    public void modifyMemorized(boolean isMemorized) {
        this.isMemorized = isMemorized;
    }

    /**
     * 본인 단어장 항목인지 확인한다. 아니면 403-2.
     */
    public void checkActorCanModify(Member actor) {
        if (actor == null || member.getId() != actor.getId())
            throw new ServiceException("403-2", "본인 단어장의 단어만 변경할 수 있습니다.");
    }

    public void checkActorCanDelete(Member actor) {
        if (actor == null || member.getId() != actor.getId())
            throw new ServiceException("403-2", "본인 단어장의 단어만 삭제할 수 있습니다.");
    }
}
