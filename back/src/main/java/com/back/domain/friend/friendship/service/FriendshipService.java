package com.back.domain.friend.friendship.service;

import com.back.domain.friend.friendship.dto.PlayingGameDto;
import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class FriendshipService {
    private final FriendshipRepository friendshipRepository;
    private final MemberRepository memberRepository;
    // 방 서버가 구현한 빈을 등록하기 전에도 친구 기능이 뜨도록, 없을 수 있는 빈으로 받는다.
    private final ObjectProvider<PlayingGameFinder> playingGameFinderProvider;

    /**
     * 친구 요청을 보낸다.
     * 자기 자신이면 400-1, 없는 회원이면 404-1, 이미 친구면 409-3, 둘 사이에 요청이 이미 있으면 409-4.
     * <p>
     * 상대가 먼저 보낸 요청이 있을 때 자동으로 수락하지 않고 409-4로 알린다.
     * 요청을 보내려던 동작이 친구 맺기로 바뀌면 사용자가 의도하지 않은 결과가 되기 때문이다.
     * <p>
     * 주의: 동시 요청이 겹쳐 DB 유니크 제약에서 409-4가 나면, 그때는 이미 트랜잭션이 롤백 전용으로 바뀌어 있다.
     * 호출하는 쪽이 같은 트랜잭션 안에서 이 409-4를 잡고 계속 진행하면 커밋할 때 UnexpectedRollbackException이 난다.
     *
     * @param requester  요청을 보내는 회원. DB에서 조회한 엔티티여야 한다.
     * @param receiverId 요청을 받을 회원의 id
     */
    @Transactional
    public Friendship request(Member requester, long receiverId) {
        if (requester.getId() == receiverId)
            throw new ServiceException("400-1", "자기 자신에게는 친구 요청을 보낼 수 없습니다.");

        Member receiver = memberRepository.findById(receiverId).get();

        Optional<Friendship> existing = findByMembers(requester.getId(), receiverId);

        if (existing.isPresent())
            throw alreadyExists(existing.get(), requester);

        try {
            // 두 사람이 동시에 서로에게 요청하면 위 확인을 둘 다 통과할 수 있어, DB 유니크 제약을 최종 방어선으로 둔다.
            return friendshipRepository.saveAndFlush(new Friendship(requester, receiver));
        } catch (DataIntegrityViolationException e) {
            // 두 회원 조합의 유니크 제약 위반일 때만 409-4로 바꾸고, 다른 무결성 오류는 그대로 올린다.
            if (isMemberPairUniqueViolation(e))
                throw new ServiceException("409-4", "이미 친구 요청이 있습니다.");

            throw e;
        }
    }

    @Transactional(readOnly = true)
    public Optional<Friendship> findById(long id) {
        return friendshipRepository.findById(id);
    }

    /**
     * 두 회원의 관계를 찾는다. 어느 쪽 id를 먼저 넘겨도 된다.
     */
    @Transactional(readOnly = true)
    public Optional<Friendship> findByMembers(long memberId, long otherMemberId) {
        return friendshipRepository.findByMemberLowIdAndMemberHighId(
                Math.min(memberId, otherMemberId),
                Math.max(memberId, otherMemberId)
        );
    }

    /**
     * 회원의 친구(수락된 관계만) 목록. 친구 닉네임 순.
     *
     * @param page 1부터 센다.
     */
    @Transactional(readOnly = true)
    public Page<Friendship> findFriends(long memberId, int page, int pageSize) {
        return friendshipRepository.findFriends(memberId, PageRequest.of(page - 1, pageSize));
    }

    /**
     * 회원이 받은 친구 요청(아직 수락하지 않은 것) 목록. 최근에 받은 순.
     *
     * @param page 1부터 센다.
     */
    @Transactional(readOnly = true)
    public Page<Friendship> findReceivedRequests(long memberId, int page, int pageSize) {
        return friendshipRepository.findReceivedRequests(memberId, PageRequest.of(page - 1, pageSize));
    }

    /**
     * 회원이 보낸 친구 요청(상대가 아직 수락하지 않은 것) 목록. 최근에 보낸 순.
     *
     * @param page 1부터 센다.
     */
    @Transactional(readOnly = true)
    public Page<Friendship> findSentRequests(long memberId, int page, int pageSize) {
        return friendshipRepository.findSentRequests(memberId, PageRequest.of(page - 1, pageSize));
    }

    /**
     * 친구로 추가할 회원을 닉네임으로 찾는다. 닉네임에 검색어가 들어가면 찾고, 본인과 운영 계정은 빼고, 대소문자는 가리지 않는다.
     * 닉네임은 겹칠 수 있어 한 명으로 정하지 않고 목록으로 준다. 검색어와 똑같은 닉네임이 먼저 나온다.
     *
     * @param nickname 검색어. 비어 있으면 안 된다. (비어 있으면 모든 회원이 나온다)
     * @param page     1부터 센다.
     */
    @Transactional(readOnly = true)
    public Page<Member> searchMembers(long memberId, String nickname, int page, int pageSize) {
        return memberRepository.searchByNickname(
                memberId,
                escapeLike(nickname),
                nickname,
                PageRequest.of(page - 1, pageSize)
        );
    }

    /**
     * 회원과 넘긴 회원들 사이의 관계(요청 포함)를 찾는다. (상대 회원 ID → 관계) 관계가 없는 회원은 키가 없다.
     */
    @Transactional(readOnly = true)
    public Map<Long, Friendship> findRelations(long memberId, Collection<Long> otherIds) {
        if (otherIds.isEmpty()) return Map.of();

        Map<Long, Friendship> relations = new HashMap<>();

        for (Friendship friendship : friendshipRepository.findAllByMemberAndOthers(memberId, otherIds))
            relations.put(friendship.getOtherMember(memberId).getId(), friendship);

        return relations;
    }

    /** 회원의 친구(수락된 것만) 회원 ID 전체. 접속 상태가 바뀌었을 때 알릴 친구를 고를 때 쓴다 */
    @Transactional(readOnly = true)
    public List<Long> findFriendIds(long memberId) {
        return friendshipRepository.findFriendIds(memberId);
    }

    /**
     * 넘긴 회원 중 지금 방에 들어가 있는 회원의 플레이 중인 게임을 찾는다. (회원 ID → 게임)
     * 방 서버가 {@link PlayingGameFinder}를 아직 등록하지 않았으면 빈 맵을 돌려준다.
     * <p>
     * 플레이 중인 게임은 친구 목록에 덧붙이는 정보다. 방 서버가 실패하거나 null을 돌려줘도
     * 친구 목록까지 막히지 않게, 로그만 남기고 아무도 플레이 중이 아닌 것으로 본다.
     */
    public Map<Long, PlayingGameDto> findPlayingGames(Collection<Long> memberIds) {
        PlayingGameFinder finder = playingGameFinderProvider.getIfAvailable();

        if (finder == null || memberIds.isEmpty()) return Map.of();

        try {
            Map<Long, PlayingGameDto> playingGames = finder.findByMemberIds(memberIds);

            return playingGames == null ? Map.of() : playingGames;
        } catch (RuntimeException e) {
            log.warn("플레이 중인 게임을 가져오지 못했습니다. 친구 목록은 게임 정보 없이 응답합니다.", e);

            return Map.of();
        }
    }

    /**
     * 받은 요청을 수락한다. 이미 친구면 409-3.
     * 수락하는 사이에 상대가 요청을 취소했으면 409-5.
     */
    @Transactional
    public void accept(Friendship friendship) {
        friendship.accept();

        flushOrConflict();
    }

    /**
     * 받은 요청을 거절한다. 행을 지우므로, 거절당한 사람이 나중에 다시 요청할 수 있다.
     * 이미 수락한 관계면 409-3. (친구를 끊으려면 삭제를 쓴다)
     * 거절하는 사이에 상대가 요청을 취소했으면 409-5.
     */
    @Transactional
    public void reject(Friendship friendship) {
        if (friendship.isAccepted())
            throw new ServiceException("409-3", "이미 친구입니다.");

        friendshipRepository.delete(friendship);

        flushOrConflict();
    }

    /**
     * 관계를 지운다. 친구 삭제, 보낸 요청 취소에 쓴다.
     * 지우는 사이에 상대가 먼저 지웠으면 409-5.
     */
    @Transactional
    public void delete(Friendship friendship) {
        friendshipRepository.delete(friendship);

        flushOrConflict();
    }

    /**
     * 바꾼 내용을 바로 DB에 보내고, 그 사이에 다른 요청이 같은 행을 지웠으면 409-5로 알린다.
     * <p>
     * 읽어 둔 행이 이미 지워졌으면 UPDATE·DELETE가 0행이 되어 OptimisticLockingFailureException이 난다.
     * 커밋 때까지 두면 컨트롤러 밖에서 터져 500-1이 되므로 여기서 미리 보낸다.
     * <p>
     * 주의: 409-5가 나면 트랜잭션은 이미 롤백 전용이다. 같은 트랜잭션 안에서 잡고 계속 진행하면 안 된다.
     */
    private void flushOrConflict() {
        try {
            friendshipRepository.flush();
        } catch (OptimisticLockingFailureException e) {
            throw new ServiceException("409-5", "친구 요청 상태가 방금 바뀌었습니다. 다시 확인해 주세요.");
        }
    }

    /**
     * 예외 원인 중에 (member_low_id, member_high_id) 유니크 제약 위반이 있는지 확인한다.
     * DB마다 제약 이름 표기가 달라(H2는 대문자와 인덱스 정보를 덧붙임) 대소문자 무시 포함 여부로 본다.
     */
    static boolean isMemberPairUniqueViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve
                    && cve.getConstraintName() != null
                    && cve.getConstraintName().toLowerCase(Locale.ROOT).contains(Friendship.UK_MEMBER_PAIR))
                return true;
        }

        return false;
    }

    /**
     * like 검색어에서 뜻이 있는 글자(%, _)와 이스케이프 글자(!)를 그 글자 그대로 찾게 바꾼다.
     * 바꾸지 않으면 "%"만 넣어 모든 회원을 볼 수 있다. 쿼리의 escape '!'와 짝이다.
     */
    static String escapeLike(String keyword) {
        return keyword
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
    }

    private static ServiceException alreadyExists(Friendship friendship, Member requester) {
        if (friendship.isAccepted())
            return new ServiceException("409-3", "이미 친구입니다.");

        if (friendship.isRequester(requester))
            return new ServiceException("409-4", "이미 친구 요청을 보냈습니다.");

        return new ServiceException("409-4", "상대가 먼저 보낸 친구 요청이 있습니다. 받은 요청을 수락해 주세요.");
    }
}
