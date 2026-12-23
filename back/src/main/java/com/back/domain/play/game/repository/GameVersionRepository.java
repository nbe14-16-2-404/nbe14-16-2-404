package com.back.domain.play.game.repository;

import com.back.domain.play.game.dto.GameVersionDto;
import com.back.domain.play.game.entity.GameVersion;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface GameVersionRepository extends JpaRepository<GameVersion, Long> {
    Optional<GameVersion> findByGameAppIdAndVersion(long gameAppId, int version);

    /** 발행한 버전들. 최근 것부터. 맵과 스크립트는 커서 읽지 않는다 */
    @Query("""
            select new com.back.domain.play.game.dto.GameVersionDto(v.version, v.title, v.savedAt)
            from GameVersion v
            where v.gameApp.id = :gameAppId and v.version > 0
            order by v.version desc
            """)
    List<GameVersionDto> findPublished(long gameAppId, Limit limit);
}
