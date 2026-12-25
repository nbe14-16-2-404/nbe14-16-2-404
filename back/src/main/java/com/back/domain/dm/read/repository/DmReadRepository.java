package com.back.domain.dm.read.repository;

import com.back.domain.dm.read.dto.DmUnreadCountDto;
import com.back.domain.dm.read.entity.DmRead;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * 읽은 곳 저장소. 안 읽은 개수는 메시지(DmMessage)를 세어 구한다.
 */
public interface DmReadRepository extends Repository<DmRead, Long> {
    DmRead saveAndFlush(DmRead dmRead);

    @Query("select r.lastReadMessageId from DmRead r where r.member.id = :memberId and r.other.id = :otherMemberId")
    Optional<Long> findLastReadMessageId(@Param("memberId") long memberId, @Param("otherMemberId") long otherMemberId);

    /**
     * 읽은 곳을 앞으로만 옮긴다. 이미 더 뒤까지 읽었으면 그대로 둔다 (늦게 도착한 요청이 읽은 곳을 되돌리지 않게).
     *
     * @return 옮겼으면 1. 줄이 없거나 이미 그 뒤까지 읽었으면 0
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update DmRead r set r.lastReadMessageId = :messageId, r.modifiedAt = local datetime
            where r.member.id = :memberId and r.other.id = :otherMemberId and r.lastReadMessageId < :messageId
            """)
    int advance(
            @Param("memberId") long memberId,
            @Param("otherMemberId") long otherMemberId,
            @Param("messageId") long messageId
    );

    /**
     * 두 회원의 대화에서 id가 maxMessageId 이하인 가장 새 메시지의 id. 없으면 비어 있다.
     * 작은 id를 memberLowId에 넘겨야 한다 (DmMessage 참고).
     */
    @Query("""
            select max(m.id) from DmMessage m
            where m.memberLowId = :memberLowId and m.memberHighId = :memberHighId and m.id <= :maxMessageId
            """)
    Optional<Long> findLatestMessageIdUpTo(
            @Param("memberLowId") long memberLowId,
            @Param("memberHighId") long memberHighId,
            @Param("maxMessageId") long maxMessageId
    );

    /**
     * 지금 친구인 상대가 회원에게 보낸 메시지 중 안 읽은 것의 개수를 상대별로 센다. 안 읽은 것이 없는 상대는 나오지 않는다.
     * <p>
     * 친구 관계에서 시작해 읽은 곳을 붙이고, 그 뒤의 메시지만 찾는다. 친구 관계의 (memberLow, memberHigh)가
     * 메시지의 (memberLowId, memberHighId)와 같은 값이라, 대화를 찾는 인덱스(idx_dm_message_pair)에서
     * "읽은 곳보다 큰 id" 범위만 읽을 수 있다. 이미 읽은 메시지는 훑지 않는다.
     * 받는 사람 조건으로 내가 보낸 메시지를 뺀다.
     */
    @Query("""
            select new com.back.domain.dm.read.dto.DmUnreadCountDto(m.sender.id, count(m))
            from Friendship f
            left join DmRead r
              on r.member.id = :memberId
             and r.other.id = case when f.memberLow.id = :memberId then f.memberHigh.id else f.memberLow.id end
            join DmMessage m
              on m.memberLowId = f.memberLow.id
             and m.memberHighId = f.memberHigh.id
             and m.id > coalesce(r.lastReadMessageId, 0L)
            where f.status = com.back.domain.friend.friendship.entity.FriendshipStatus.ACCEPTED
              and (f.memberLow.id = :memberId or f.memberHigh.id = :memberId)
              and m.receiver.id = :memberId
            group by m.sender.id
            order by m.sender.id
            """)
    List<DmUnreadCountDto> countUnreadFromFriends(@Param("memberId") long memberId);

    /**
     * 한 상대가 회원에게 보낸 메시지 중 id가 afterMessageId보다 큰 것의 개수. 친구인지는 보지 않는다.
     * 작은 id를 memberLowId에 넘겨야 한다 (DmMessage 참고).
     */
    @Query("""
            select count(m) from DmMessage m
            where m.memberLowId = :memberLowId and m.memberHighId = :memberHighId and m.id > :afterMessageId
              and m.receiver.id = :memberId
            """)
    long countReceivedAfter(
            @Param("memberLowId") long memberLowId,
            @Param("memberHighId") long memberHighId,
            @Param("memberId") long memberId,
            @Param("afterMessageId") long afterMessageId
    );
}
