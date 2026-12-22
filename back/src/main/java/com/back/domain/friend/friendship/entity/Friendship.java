package com.back.domain.friend.friendship.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.exception.ServiceException;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static jakarta.persistence.EnumType.STRING;
import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 두 회원의 친구 관계. 요청을 보내면 PENDING으로 만들어지고, 받은 사람이 수락하면 ACCEPTED가 된다.
 * <p>
 * 같은 두 사람의 관계는 한 행만 저장한다. 요청한 사람·받은 사람 순서로 저장하면
 * A가 B에게, B가 A에게 요청했을 때 (A, B)와 (B, A) 두 행이 생길 수 있다.
 * 그래서 누가 요청했는지와 상관없이 id가 작은 회원을 memberLow, 큰 회원을 memberHigh에 두고
 * 두 컬럼의 조합에 유니크 제약을 건다. 요청한 사람은 requester에 따로 적는다. (기획서 v2 검토안 6번)
 */
@Entity
@Table(
        uniqueConstraints = @UniqueConstraint(
                name = Friendship.UK_MEMBER_PAIR,
                columnNames = {"member_low_id", "member_high_id"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Friendship extends BaseEntity {
    /** (member_low_id, member_high_id) 유니크 제약 이름. 중복 저장 예외를 구분할 때도 쓴다. */
    public static final String UK_MEMBER_PAIR = "uk_friendship_member_pair";

    // 두 회원 중 id가 작은 회원
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "member_low_id")
    private Member memberLow;

    // 두 회원 중 id가 큰 회원
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "member_high_id")
    private Member memberHigh;

    // 친구 요청을 보낸 회원. memberLow와 memberHigh 중 한 명이다.
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "requester_id")
    private Member requester;

    @Enumerated(STRING)
    @Column(nullable = false)
    private FriendshipStatus status;

    /**
     * 친구 요청을 만든다. (아직 저장하지 않았다)
     *
     * @param requester 요청을 보내는 회원
     * @param receiver  요청을 받는 회원. requester와 달라야 한다.
     */
    public Friendship(Member requester, Member receiver) {
        if (requester.getId() == receiver.getId())
            throw new IllegalArgumentException("자기 자신과는 친구 관계를 만들 수 없습니다.");

        boolean isRequesterLow = requester.getId() < receiver.getId();

        this.memberLow = isRequesterLow ? requester : receiver;
        this.memberHigh = isRequesterLow ? receiver : requester;
        this.requester = requester;
        this.status = FriendshipStatus.PENDING;
    }

    // 요청을 받은 회원. 두 회원 중 요청한 사람이 아닌 쪽이다.
    public Member getReceiver() {
        return memberLow.getId() == requester.getId() ? memberHigh : memberLow;
    }

    public boolean isPending() {
        return status == FriendshipStatus.PENDING;
    }

    public boolean isAccepted() {
        return status == FriendshipStatus.ACCEPTED;
    }

    public boolean isRequester(Member member) {
        return member != null && requester.getId() == member.getId();
    }

    public boolean isReceiver(Member member) {
        return member != null && getReceiver().getId() == member.getId();
    }

    // 이 관계의 두 회원 중 한 명인지
    public boolean isMember(Member member) {
        return isRequester(member) || isReceiver(member);
    }

    /**
     * 이 관계에서 넘긴 회원의 상대를 돌려준다. 넘긴 회원이 이 관계의 회원이 아니면 IllegalArgumentException.
     */
    public Member getOtherMember(long memberId) {
        if (memberLow.getId() == memberId) return memberHigh;
        if (memberHigh.getId() == memberId) return memberLow;

        throw new IllegalArgumentException("이 친구 관계의 회원이 아닙니다.");
    }

    /**
     * 요청을 수락해 친구가 된다. 이미 친구면 409-3.
     */
    public void accept() {
        if (isAccepted())
            throw new ServiceException("409-3", "이미 친구입니다.");

        this.status = FriendshipStatus.ACCEPTED;
    }

    /**
     * 요청을 받은 사람인지 확인한다. 아니면 403-2. (요청한 사람이 자기 요청을 수락할 수 없다)
     */
    public void checkActorCanAccept(Member actor) {
        if (!isReceiver(actor))
            throw new ServiceException("403-2", "받은 친구 요청만 수락할 수 있습니다.");
    }

    public void checkActorCanReject(Member actor) {
        if (!isReceiver(actor))
            throw new ServiceException("403-2", "받은 친구 요청만 거절할 수 있습니다.");
    }

    /**
     * 이 관계의 두 회원 중 한 명인지 확인한다. 아니면 403-2.
     * 친구 삭제는 둘 다 할 수 있고, 아직 수락 전이면 요청한 사람의 취소와 받은 사람의 거절이 모두 여기에 해당한다.
     */
    public void checkActorCanDelete(Member actor) {
        if (!isMember(actor))
            throw new ServiceException("403-2", "본인의 친구 관계만 삭제할 수 있습니다.");
    }
}
