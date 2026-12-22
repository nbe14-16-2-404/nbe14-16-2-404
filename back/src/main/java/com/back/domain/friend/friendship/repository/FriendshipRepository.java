package com.back.domain.friend.friendship.repository;

import com.back.domain.friend.friendship.entity.Friendship;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FriendshipRepository extends JpaRepository<Friendship, Long> {
    // 두 회원의 관계. 작은 id를 앞에 넘겨야 한다. (Friendship 참고)
    Optional<Friendship> findByMemberLowIdAndMemberHighId(long memberLowId, long memberHighId);
}
