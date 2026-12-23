package com.back.domain.play.game.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.datastore.DataStoreService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameVersion;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.repository.GameVersionRepository;
import com.back.domain.play.secret.GameSecretRepository;
import com.back.domain.shop.product.repository.ProductRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 게임 삭제. 상품·비밀키·저장값처럼 게임에 딸린 것을 모두 알아야 해서 {@link GameAppService}와 나눴다.
 * 상품 쪽이 게임을 참조하므로, GameAppService가 상품을 참조하면 서로 물린다. 다른 서비스가 이 서비스를 참조하지 않게 한다.
 */
@Service
@RequiredArgsConstructor
public class GameAppDeleteService {
    private final GameAppRepository gameAppRepository;
    private final GameVersionRepository gameVersionRepository;
    private final GameSecretRepository gameSecretRepository;
    private final ProductRepository productRepository;
    private final DataStoreService dataStoreService;

    /**
     * 발행 전 게임을 초안·비밀키·저장값과 함께 지운다. 되돌릴 수 없다.
     * 발행했거나, 비공개 처리됐거나, 상품이 있거나, 테스트 플레이 중이면 409-7.
     * <p>
     * 게임 행을 잠그므로 그 사이의 저장·발행·비밀키·상품 등록은 기다렸다가 404-1이 된다.
     * 테스트 플레이 방은 저장소를 연 뒤 {@link GameAppService#checkExists}로 같은 행을 잠가 확인하므로, 지운 게임의 방이 열리지 않는다.
     */
    @Transactional
    public void delete(Member actor, long id) {
        GameApp gameApp = gameAppRepository.findWithLockById(id).get();
        gameApp.checkOwner(actor);
        gameApp.checkDeletable();
        if (productRepository.existsByGameAppId(id))
            throw new ServiceException("409-7", "상품이 등록된 게임은 삭제할 수 없습니다.");
        if (dataStoreService.isOpen(id))
            throw new ServiceException("409-7", "테스트 플레이 중인 게임은 삭제할 수 없습니다. 플레이 창을 닫고 잠시 뒤 다시 시도해 주세요.");

        dataStoreService.deleteAll(id);
        gameSecretRepository.deleteByGameAppId(id);
        gameVersionRepository.delete(gameVersionRepository.findByGameAppIdAndVersion(id, GameVersion.DRAFT).get());
        gameAppRepository.delete(gameApp);
    }
}
