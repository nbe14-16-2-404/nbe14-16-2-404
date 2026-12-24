package com.back.domain.play.game.repository;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GameAppRepository extends JpaRepository<GameApp, Long> {
    // 목록은 만든 사람 닉네임까지 보여 주므로 owner를 한 번에 읽는다. (게임마다 회원을 따로 조회하지 않게)
    @EntityGraph(attributePaths = "owner")
    Page<GameApp> findByStatus(GameAppStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "owner")
    Page<GameApp> findByStatusAndPublishedVersionGreaterThan(GameAppStatus status, int publishedVersion, Pageable pageable);

    // Containing은 검색어의 %와 _를 그 글자 그대로 찾는다.
    @EntityGraph(attributePaths = "owner")
    Page<GameApp> findByStatusAndTitleContainingIgnoreCase(GameAppStatus status, String title, Pageable pageable);

    @EntityGraph(attributePaths = "owner")
    Page<GameApp> findByOwnerId(long ownerId, Pageable pageable);

    @EntityGraph(attributePaths = "owner")
    List<GameApp> findByIdIn(Collection<Long> ids);

    Optional<GameApp> findByIdAndStatus(long id, GameAppStatus status);

    boolean existsByTitle(String title);

    /** 게임이 있고, 그 회원이 주인이 아닌지 */
    boolean existsByIdAndOwnerIdNot(long id, long memberId);
    Optional<GameApp> findFirstByOwnerIdAndTitleOrderById(long ownerId, String title);

    // 저장·발행이 겹치면 저장 중인 초안이 발행되거나 버전 번호가 겹칠 수 있어, 게임 행을 잠그고 한 번에 하나씩 처리한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameApp> findWithLockById(long id);
}
