package com.back.domain.friend.friendship.repository;

import com.back.domain.friend.friendship.entity.Friendship;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface FriendshipRepository extends JpaRepository<Friendship, Long> {
    // 두 회원의 관계. 작은 id를 앞에 넘겨야 한다. (Friendship 참고)
    Optional<Friendship> findByMemberLowIdAndMemberHighId(long memberLowId, long memberHighId);

    /**
     * 회원의 친구 관계(수락된 것만)를 친구 닉네임 순으로 찾는다.
     * 회원이 low·high 어느 쪽에 있든 찾고, 목록에서 두 회원을 모두 쓰므로 함께 가져온다.
     * 닉네임이 같으면 순서가 쪽마다 흔들리지 않게 id로 한 번 더 정렬한다.
     */
    @Query(
            value = """
                    select f from Friendship f
                    join fetch f.memberLow ml
                    join fetch f.memberHigh mh
                    where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.ACCEPTED
                      and (ml.id = :memberId or mh.id = :memberId)
                    order by case when ml.id = :memberId then mh.nickname else ml.nickname end asc, f.id asc
                    """,
            countQuery = """
                    select count(f) from Friendship f
                    where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.ACCEPTED
                      and (f.memberLow.id = :memberId or f.memberHigh.id = :memberId)
                    """
    )
    Page<Friendship> findFriends(@Param("memberId") long memberId, Pageable pageable);
}
