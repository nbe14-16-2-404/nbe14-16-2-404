package com.back.domain.play.game.repository;

import com.back.domain.play.game.entity.GameVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GameVersionRepository extends JpaRepository<GameVersion, Long> {
    Optional<GameVersion> findByGameAppIdAndVersion(long gameAppId, int version);
}
