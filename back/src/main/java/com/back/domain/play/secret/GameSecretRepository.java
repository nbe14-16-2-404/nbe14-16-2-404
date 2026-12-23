package com.back.domain.play.secret;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GameSecretRepository extends JpaRepository<GameSecret, Long> {
    List<GameSecret> findByGameAppIdOrderByName(long gameAppId);

    Optional<GameSecret> findByGameAppIdAndName(long gameAppId, String name);

    void deleteByGameAppId(long gameAppId);
}
