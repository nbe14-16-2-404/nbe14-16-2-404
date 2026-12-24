package com.back.domain.dm.message.service;

import com.back.domain.dm.message.dto.DmMessageDto;
import com.back.domain.dm.message.dto.DmMessagePageDto;
import com.back.domain.dm.message.entity.DmMessage;
import com.back.domain.dm.message.repository.DmMessageRepository;
import com.back.domain.friend.friendship.entity.FriendshipStatus;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.NoSuchElementException;

/**
 * 친구끼리 주고받는 1:1 메시지(DM).
 * <p>
 * 보내기는 REST로 받는다. STOMP 연결(/ws/stomp)은 서버가 보내기만 하고 화면이 보내는 메시지는 받지 않는다 (StompConfig).
 * 메시지를 저장한 뒤, 받는 사람이 접속해 있으면 /user/queue/dm 으로 바로 보낸다.
 * 접속해 있지 않으면 아무 일도 일어나지 않고, 다음에 들어와서 기록 조회로 본다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DmService {
    /** 받는 사람의 구독 주소. 화면은 /user/queue/dm 을 구독한다. */
    public static final String DESTINATION = "/queue/dm";
    /** 기록 조회 한 번에 주는 메시지 수 */
    public static final int PAGE_SIZE = 30;

    private final DmMessageRepository dmMessageRepository;
    private final MemberRepository memberRepository;
    private final FriendshipService friendshipService;
    private final SimpMessagingTemplate messaging;

    /**
     * 친구에게 메시지를 보낸다.
     *
     * @param sender     보내는 회원
     * @param receiverId 받는 회원의 id
     * @param content    내용. 길이와 빈 값은 컨트롤러에서 검사한다.
     * @throws ServiceException       자기 자신이면 400-1, 친구가 아니면 403-7
     * @throws NoSuchElementException 없는 회원이면 (404-1로 응답)
     */
    @Transactional
    public DmMessageDto send(Member sender, long receiverId, String content) {
        Member receiver = findOther(sender, receiverId);

        // 수락된 친구만. 요청만 보낸 상태(PENDING)는 친구가 아니다.
        boolean isFriend = friendshipService.findByMembers(sender.getId(), receiverId)
                .filter(friendship -> friendship.getStatus() == FriendshipStatus.ACCEPTED)
                .isPresent();
        if (!isFriend)
            throw new ServiceException("403-7", "친구에게만 메시지를 보낼 수 있습니다.");

        DmMessage message = dmMessageRepository.save(
                // sender는 로그인 정보로 만든 객체라(Rq.getActor) DB에서 읽은 엔티티가 아니다. id로 참조만 얻는다.
                new DmMessage(memberRepository.getReferenceById(sender.getId()), receiver, content)
        );
        DmMessageDto dto = new DmMessageDto(message);

        deliverAfterCommit(dto);

        return dto;
    }

    /**
     * 상대와 주고받은 메시지를 최근 것부터 한 쪽 읽는다.
     * <p>
     * 지금 친구인지는 보지 않는다. 내가 주고받은 메시지만 나오므로, 친구를 끊은 뒤에도 지난 대화는 읽을 수 있다.
     *
     * @param cursor 이 id보다 오래된 메시지부터. null이면 가장 최근 것부터
     * @throws ServiceException       자기 자신이면 400-1
     * @throws NoSuchElementException 없는 회원이면 (404-1로 응답)
     */
    @Transactional(readOnly = true)
    public DmMessagePageDto findMessages(Member member, long otherMemberId, Long cursor) {
        findOther(member, otherMemberId);

        // 다음 쪽이 있는지 알려고 하나 더 읽는다.
        List<DmMessage> found = dmMessageRepository.findConversation(
                Math.min(member.getId(), otherMemberId),
                Math.max(member.getId(), otherMemberId),
                cursor == null ? Long.MAX_VALUE : cursor,
                PageRequest.of(0, PAGE_SIZE + 1)
        );

        boolean hasNext = found.size() > PAGE_SIZE;
        List<DmMessageDto> messages = found.stream().limit(PAGE_SIZE).map(DmMessageDto::new).toList();

        return new DmMessagePageDto(messages, hasNext ? messages.getLast().id() : null);
    }

    /** 대화 상대를 찾는다. 자기 자신이면 400-1, 없는 회원이면 NoSuchElementException */
    private Member findOther(Member member, long otherMemberId) {
        if (member.getId() == otherMemberId)
            throw new ServiceException("400-1", "자기 자신과는 메시지를 주고받을 수 없습니다.");

        return memberRepository.findById(otherMemberId).orElseThrow();
    }

    /**
     * 저장이 커밋된 뒤에 받는 사람에게 보낸다.
     * 커밋 전에 보내면, 받은 화면이 기록을 다시 조회했을 때 그 메시지가 아직 없거나 (롤백되면) 끝내 없을 수 있다.
     */
    private void deliverAfterCommit(DmMessageDto dto) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deliver(dto);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deliver(dto);
            }
        });
    }

    /**
     * 받는 사람의 모든 연결(탭)에 보낸다. 접속해 있지 않으면 받는 연결이 없어 아무 일도 일어나지 않는다.
     * 메시지는 이미 저장됐으므로, 실시간 전달에 실패해도 보내기 요청은 성공으로 둔다. 받는 사람은 기록 조회로 볼 수 있다.
     */
    private void deliver(DmMessageDto dto) {
        try {
            messaging.convertAndSendToUser(String.valueOf(dto.receiverId()), DESTINATION, dto);
        } catch (RuntimeException e) {
            log.warn("DM을 실시간으로 전달하지 못했습니다: messageId={}", dto.id(), e);
        }
    }
}
