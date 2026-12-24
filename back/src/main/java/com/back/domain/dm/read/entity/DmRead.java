package com.back.domain.dm.read.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 회원이 한 상대와의 대화를 어디까지 읽었는지. (회원, 상대)마다 한 줄이다.
 * <p>
 * 메시지마다 읽음 여부를 적지 않고 "마지막으로 읽은 메시지 id"만 둔다. 메시지 id는 보낸 순서대로 커지므로,
 * 그 id보다 큰 받은 메시지가 안 읽은 메시지다. 메시지 테이블(DmMessage)은 고치지 않아도 된다.
 * <p>
 * 한 번도 읽음으로 표시하지 않은 상대는 줄이 없고, 받은 메시지가 모두 안 읽은 것이다.
 * <p>
 * 감수하는 한계: id는 저장할 때 정해지지만 메시지는 커밋돼야 보인다. 두 사람이 거의 동시에 보내면 id가 작은 메시지가
 * 더 늦게 보일 수 있다. 상대의 10번이 커밋되기 전에 내 11번이 먼저 보여 화면이 11까지 읽음으로 표시하면,
 * 뒤늦게 보이는 10번은 안 읽은 개수에 들어가지 않는다. 보내는 트랜잭션이 짧아 드물고, 메시지는 대화에 그대로 있다.
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(
        name = "uk_dm_read_member_other", columnNames = {"member_id", "other_member_id"}
))
@Getter
@NoArgsConstructor(access = PROTECTED)
public class DmRead extends BaseEntity {
    // 읽은 회원
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "member_id")
    private Member member;

    // 대화 상대
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "other_member_id")
    private Member other;

    // 이 id까지 읽었다. 뒤로 가지 않는다 (DmReadRepository.advance).
    @Column(nullable = false)
    private long lastReadMessageId;

    public DmRead(Member member, Member other, long lastReadMessageId) {
        this.member = member;
        this.other = other;
        this.lastReadMessageId = lastReadMessageId;
    }
}
