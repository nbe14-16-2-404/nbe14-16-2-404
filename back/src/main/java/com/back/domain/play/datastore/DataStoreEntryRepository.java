package com.back.domain.play.datastore;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface DataStoreEntryRepository extends JpaRepository<DataStoreEntry, Long> {
    List<DataStoreEntry> findByGameAppIdAndScope(long gameAppId, DataStoreScope scope);

    List<DataStoreEntry> findByGameAppIdAndScopeAndKeyIn(long gameAppId, DataStoreScope scope, Collection<String> keys);

    // 저장값은 수천 개일 수 있어 하나씩 읽어 지우지 않고 한 번에 지운다.
    @Modifying
    @Query("delete from DataStoreEntry e where e.gameAppId = :gameAppId")
    void deleteAllByGameAppId(long gameAppId);

    @Modifying
    @Query("delete from DataStoreEntry e where e.gameAppId = :gameAppId and e.scope = :scope")
    void deleteAllByGameAppIdAndScope(long gameAppId, DataStoreScope scope);
}
