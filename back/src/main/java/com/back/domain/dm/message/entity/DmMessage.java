package com.back.domain.dm.message.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 1:1 메시지(DM) 한 개. 보낸 뒤에는 고치지 않으므로 setter가 없고 @Immutable이다.
 * <p>
 * 두 사람의 대화를 한 번에 찾으려고 보낸 사람·받는 사람과 별도로 (memberLowId, memberHighId)를 적는다.
 * 누가 보냈든 id가 작은 회원이 low, 큰 회원이 high다 (Friendship과 같은 방식).
 * 이 두 값이 없으면 "A가 B에게 보낸 것 또는 B가 A에게 보낸 것"을 or 조건으로 찾아야 해서 인덱스를 제대로 쓰지 못한다.
 */
@Entity
@Immutable
@Table(indexes = @Index(name = "idx_dm_message_pair", columnList = "member_low_id, member_high_id, id"))
@Getter
@NoArgsConstructor(access = PROTECTED)
public class DmMessage extends BaseEntity {
    public static final int MAX_CONTENT_LENGTH = 500;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "sender_id")
    private Member sender;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "receiver_id")
    private Member receiver;

    // 두 회원 중 작은 id
    @Column(name = "member_low_id", nullable = false)
    private long memberLowId;

    // 두 회원 중 큰 id
    @Column(name = "member_high_id", nullable = false)
    private long memberHighId;

    @Column(nullable = false, length = MAX_CONTENT_LENGTH)
    private String content;

    /**
     * @param sender   보낸 회원
     * @param receiver 받는 회원. sender와 달라야 한다.
     */
    public DmMessage(Member sender, Member receiver, String content) {
        if (sender.getId() == receiver.getId())
            throw new IllegalArgumentException("자기 자신에게는 메시지를 보낼 수 없습니다.");

        this.sender = sender;
        this.receiver = receiver;
        this.memberLowId = Math.min(sender.getId(), receiver.getId());
        this.memberHighId = Math.max(sender.getId(), receiver.getId());
        this.content = content;
    }
}
