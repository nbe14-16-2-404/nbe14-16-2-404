package com.back.domain.play.datastore;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.repository.GameAppRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 게임 주인이 테스트 플레이의 저장값을 보고 비운다.
 * 공개 게임의 저장값은 플레이어의 기록이라 여기서 다루지 않는다.
 */
@Service
@RequiredArgsConstructor
public class DraftDataService {
    private final GameAppRepository gameAppRepository;
    private final DataStoreService dataStoreService;

    public List<DraftDataDto> findAll(Member actor, long gameAppId) {
        checkOwner(actor, gameAppId);
        return dataStoreService.findAll(gameAppId, DataStoreScope.DRAFT).entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new DraftDataDto(e.getKey(), e.getValue()))
                .toList();
    }

    /** 커밋까지 마친 뒤 방이 열려야 해서 @Transactional 을 쓰지 않는다. */
    public void clear(Member actor, long gameAppId) {
        checkOwner(actor, gameAppId);
        dataStoreService.clear(gameAppId, DataStoreScope.DRAFT);
    }

    private void checkOwner(Member actor, long gameAppId) {
        gameAppRepository.findById(gameAppId).get().checkOwner(actor);
    }
}
