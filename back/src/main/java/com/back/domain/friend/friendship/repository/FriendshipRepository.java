package com.back.domain.friend.friendship.repository;

import com.back.domain.friend.friendship.entity.Friendship;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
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

    /**
     * 회원이 받은 친구 요청(아직 수락하지 않은 것)을 최근에 받은 순으로 찾는다.
     * 목록에서 보낸 사람을 쓰므로 함께 가져온다.
     */
    @Query(
            value = """
                    select f from Friendship f
                    join fetch f.requester r
                    where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.PENDING
                      and r.id <> :memberId
                      and (f.memberLow.id = :memberId or f.memberHigh.id = :memberId)
                    order by f.id desc
                    """,
            countQuery = """
                    select count(f) from Friendship f
                    where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.PENDING
                      and f.requester.id <> :memberId
                      and (f.memberLow.id = :memberId or f.memberHigh.id = :memberId)
                    """
    )
    Page<Friendship> findReceivedRequests(@Param("memberId") long memberId, Pageable pageable);

    /**
     * 회원이 보낸 친구 요청(상대가 아직 수락하지 않은 것)을 최근에 보낸 순으로 찾는다.
     * 목록에서 받는 사람을 쓰는데 low·high 어느 쪽인지 모르므로 둘 다 함께 가져온다.
     */
    @Query(
            value = """
                    select f from Friendship f
                    join fetch f.memberLow
                    join fetch f.memberHigh
                    where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.PENDING
                      and f.requester.id = :memberId
                    order by f.id desc
                    """,
            countQuery = """
                    select count(f) from Friendship f
                    where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.PENDING
                      and f.requester.id = :memberId
                    """
    )
    Page<Friendship> findSentRequests(@Param("memberId") long memberId, Pageable pageable);

    /**
     * 회원의 친구(수락된 것만) 회원 ID를 모두 찾는다. 접속 상태가 바뀌었을 때 알릴 친구를 고를 때 쓴다.
     */
    @Query("""
            select case when f.memberLow.id = :memberId then f.memberHigh.id else f.memberLow.id end
            from Friendship f
            where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.ACCEPTED
              and (f.memberLow.id = :memberId or f.memberHigh.id = :memberId)
            """)
    List<Long> findFriendIds(@Param("memberId") long memberId);

    /**
     * 회원과 넘긴 회원들 사이의 관계(요청 포함)를 한 번에 찾는다. 회원 검색 결과에 관계를 붙일 때 쓴다.
     */
    @Query("""
            select f from Friendship f
            where (f.memberLow.id = :memberId and f.memberHigh.id in :otherIds)
               or (f.memberHigh.id = :memberId and f.memberLow.id in :otherIds)
            """)
    List<Friendship> findAllByMemberAndOthers(
            @Param("memberId") long memberId,
            @Param("otherIds") Collection<Long> otherIds
    );
}
