package com.back.domain.dm.read.service;

import com.back.domain.dm.read.dto.DmReadDto;
import com.back.domain.dm.read.dto.DmUnreadCountDto;
import com.back.domain.dm.read.dto.DmUnreadDto;
import com.back.domain.dm.read.entity.DmRead;
import com.back.domain.dm.read.repository.DmReadRepository;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.global.exception.ServiceException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * DM을 어디까지 읽었는지와 안 읽은 개수.
 * <p>
 * 읽은 곳은 화면이 "이 메시지까지 봤다"고 알려 줄 때만 바뀐다. 기록 조회만으로는 읽은 것으로 치지 않는다
 * (조회해 놓고 보지 않았을 수 있고, 조회는 값을 바꾸지 않는 요청이어야 한다).
 * 상대에게 "읽음"을 알려 주는 기능은 없다.
 */
@Service
public class DmReadService {
    private final DmReadRepository dmReadRepository;
    private final FriendshipService friendshipService;
    private final MemberRepository memberRepository;
    // 읽음 표시는 실패하면 한 번 더 해야 해서(markRead) @Transactional 대신 직접 연다.
    private final TransactionTemplate writeTransaction;
    private final TransactionTemplate readOnlyTransaction;

    public DmReadService(
            DmReadRepository dmReadRepository,
            FriendshipService friendshipService,
            MemberRepository memberRepository,
            PlatformTransactionManager transactionManager
    ) {
        this.dmReadRepository = dmReadRepository;
        this.friendshipService = friendshipService;
        this.memberRepository = memberRepository;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    /**
     * 내 안 읽은 메시지를 상대별로 센다.
     * <p>
     * 지금 친구인 상대만 센다. 메시지는 친구와만 주고받고 화면도 친구와의 대화만 열 수 있어서,
     * 친구를 끊은 상대의 메시지까지 세면 열어서 지울 방법이 없는 개수가 남는다.
     * 다시 친구가 되면 그동안 읽지 않은 메시지가 다시 세어진다.
     */
    public DmUnreadDto findUnread(Member member) {
        return readOnlyTransaction.execute(status -> {
            List<Long> friendIds = friendshipService.findFriendIds(member.getId());
            if (friendIds.isEmpty()) return new DmUnreadDto(List.of());

            return new DmUnreadDto(dmReadRepository.countUnread(member.getId(), friendIds));
        });
    }

    /**
     * 상대와의 대화를 messageId까지 읽은 것으로 표시한다.
     * <p>
     * 화면이 실제로 보여 준 마지막 메시지의 id를 받는다. "지금까지 전부"로 하지 않는 이유는, 요청이 오는 사이에
     * 도착한 메시지까지 읽은 것이 되기 때문이다.
     * <ul>
     *   <li>읽은 곳은 앞으로만 간다. 이미 더 뒤까지 읽었으면 그대로다.</li>
     *   <li>messageId가 이 대화에 없는 값이면, 이 대화에서 그 값 이하인 가장 새 메시지까지로 본다.
     *       아직 오지 않은 메시지를 미리 읽은 것으로 만들 수 없다.</li>
     *   <li>지금 친구인지는 보지 않는다 (기록 조회와 같다).</li>
     * </ul>
     *
     * @throws ServiceException       자기 자신이면 400-1
     * @throws NoSuchElementException 없는 회원이면 (404-1로 응답)
     */
    public DmReadDto markRead(Member member, long otherMemberId, long messageId) {
        if (member.getId() == otherMemberId)
            throw new ServiceException("400-1", "자기 자신과는 메시지를 주고받을 수 없습니다.");

        try {
            return writeTransaction.execute(status -> markReadOnce(member.getId(), otherMemberId, messageId));
        } catch (DataIntegrityViolationException e) {
            // 이 상대의 대화를 처음 읽음으로 표시하는 요청 두 개(두 탭)가 겹치면 한쪽의 저장이 유일 제약에 걸린다.
            // 그때는 다른 쪽이 만든 줄이 있으므로, 다시 하면 그 줄을 옮긴다.
            return writeTransaction.execute(status -> markReadOnce(member.getId(), otherMemberId, messageId));
        }
    }

    private DmReadDto markReadOnce(long memberId, long otherMemberId, long messageId) {
        Member other = memberRepository.findById(otherMemberId).orElseThrow();

        Optional<Long> target = dmReadRepository.findLatestMessageIdUpTo(
                Math.min(memberId, otherMemberId),
                Math.max(memberId, otherMemberId),
                messageId
        );

        if (target.isPresent()) {
            boolean exists = dmReadRepository.findLastReadMessageId(memberId, otherMemberId).isPresent();

            if (exists) dmReadRepository.advance(memberId, otherMemberId, target.get());
            else dmReadRepository.saveAndFlush(
                    new DmRead(memberRepository.getReferenceById(memberId), other, target.get())
            );
        }

        long unreadCount = dmReadRepository.countUnread(memberId, List.of(otherMemberId)).stream()
                .mapToLong(DmUnreadCountDto::count)
                .sum();

        return new DmReadDto(
                otherMemberId,
                dmReadRepository.findLastReadMessageId(memberId, otherMemberId).orElse(null),
                unreadCount
        );
    }
}
