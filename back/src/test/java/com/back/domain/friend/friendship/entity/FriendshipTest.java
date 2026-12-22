package com.back.domain.friend.friendship.entity;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberRole;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Friendship이 두 회원을 id 순서로 저장하는지, 요청한 사람과 받은 사람을 제대로 가리는지 확인한다.
 * 스프링 없이 객체만 만들어 확인하는 단위 테스트다.
 */
public class FriendshipTest {
    private static Member member(long id) {
        return new Member(id, "user" + id, "유저" + id, MemberRole.USER);
    }

    private final Member member1 = member(1);
    private final Member member2 = member(2);
    private final Member member3 = member(3);

    @Test
    @DisplayName("id가 작은 회원이 요청하면 요청한 사람이 memberLow다")
    void t1() {
        Friendship friendship = new Friendship(member1, member2);

        assertThat(friendship.getMemberLow()).isEqualTo(member1);
        assertThat(friendship.getMemberHigh()).isEqualTo(member2);
        assertThat(friendship.getRequester()).isEqualTo(member1);
        assertThat(friendship.getReceiver()).isEqualTo(member2);
        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.PENDING);
    }

    @Test
    @DisplayName("id가 큰 회원이 요청해도 memberLow·memberHigh는 id 순서대로다")
    void t2() {
        Friendship friendship = new Friendship(member2, member1);

        // 누가 요청했든 같은 두 사람이면 (memberLow, memberHigh)가 같아야 유니크 제약이 중복을 막는다.
        assertThat(friendship.getMemberLow()).isEqualTo(member1);
        assertThat(friendship.getMemberHigh()).isEqualTo(member2);
        assertThat(friendship.getRequester()).isEqualTo(member2);
        assertThat(friendship.getReceiver()).isEqualTo(member1);
    }

    @Test
    @DisplayName("자기 자신과는 친구 관계를 만들 수 없다")
    void t3() {
        assertThatThrownBy(() -> new Friendship(member1, member(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("받은 사람만 수락·거절할 수 있다")
    void t4() {
        Friendship friendship = new Friendship(member2, member1);

        friendship.checkActorCanAccept(member1);
        friendship.checkActorCanReject(member1);

        // 요청한 사람, 관계없는 사람, 로그인하지 않은 경우
        for (Member actor : new Member[]{member2, member3, null}) {
            assertThatThrownBy(() -> friendship.checkActorCanAccept(actor))
                    .isInstanceOf(ServiceException.class)
                    .hasMessageContaining("403-2");
            assertThatThrownBy(() -> friendship.checkActorCanReject(actor))
                    .isInstanceOf(ServiceException.class)
                    .hasMessageContaining("403-2");
        }
    }

    @Test
    @DisplayName("두 회원은 모두 삭제할 수 있고, 관계없는 회원은 삭제할 수 없다")
    void t5() {
        Friendship friendship = new Friendship(member2, member1);

        friendship.checkActorCanDelete(member1);
        friendship.checkActorCanDelete(member2);

        assertThatThrownBy(() -> friendship.checkActorCanDelete(member3))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("403-2");
    }

    @Test
    @DisplayName("수락하면 ACCEPTED가 되고, 이미 친구면 다시 수락할 수 없다")
    void t6() {
        Friendship friendship = new Friendship(member1, member2);

        friendship.accept();

        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
        assertThatThrownBy(friendship::accept)
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("409-3");
    }

    @Test
    @DisplayName("관계의 한 회원을 넘기면 상대 회원을 돌려준다")
    void t7() {
        Friendship friendship = new Friendship(member2, member1);

        assertThat(friendship.getOtherMember(member1.getId())).isEqualTo(member2);
        assertThat(friendship.getOtherMember(member2.getId())).isEqualTo(member1);
    }

    @Test
    @DisplayName("관계없는 회원의 상대는 찾을 수 없다")
    void t8() {
        Friendship friendship = new Friendship(member1, member2);

        assertThatThrownBy(() -> friendship.getOtherMember(member3.getId()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
