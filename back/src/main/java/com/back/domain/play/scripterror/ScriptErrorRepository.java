package com.back.domain.play.scripterror;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ScriptErrorRepository extends JpaRepository<ScriptError, Long> {
    List<ScriptError> findByGameAppIdOrderByLastAtDescIdDesc(long gameAppId);

    @Modifying
    @Query("delete from ScriptError e where e.gameAppId = :gameAppId")
    void deleteAllByGameAppId(long gameAppId);
}
