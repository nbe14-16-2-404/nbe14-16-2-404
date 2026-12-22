package com.back.domain.play.datastore;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface DataStoreEntryRepository extends JpaRepository<DataStoreEntry, Long> {
    List<DataStoreEntry> findByGameAppIdAndScope(long gameAppId, DataStoreScope scope);

    List<DataStoreEntry> findByGameAppIdAndScopeAndKeyIn(long gameAppId, DataStoreScope scope, Collection<String> keys);
}
