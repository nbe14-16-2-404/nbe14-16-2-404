package com.back.domain.dm.message.repository;

import com.back.domain.dm.message.entity.DmMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * DM 저장소. 메시지는 보낸 뒤 고치거나 지우지 않으므로 저장과 조회만 둔다.
 */
public interface DmMessageRepository extends Repository<DmMessage, Long> {
    DmMessage save(DmMessage message);

    /**
     * 두 회원의 대화를 최근 것부터. cursor보다 id가 작은(더 오래된) 메시지만 준다.
     * 작은 id를 memberLowId에 넘겨야 한다 (DmMessage 참고). 개수는 pageable로 정한다.
     */
    @Query("""
            select m from DmMessage m
            where m.memberLowId = :memberLowId and m.memberHighId = :memberHighId and m.id < :cursor
            order by m.id desc
            """)
    List<DmMessage> findConversation(
            @Param("memberLowId") long memberLowId,
            @Param("memberHighId") long memberHighId,
            @Param("cursor") long cursor,
            Pageable pageable
    );
}
