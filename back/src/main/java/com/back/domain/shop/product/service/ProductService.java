package com.back.domain.shop.product.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ProductService {
    private final ProductRepository productRepository;
    private final GameAppRepository gameAppRepository;

    /**
     * 게임 상품을 등록한다.
     *
     * @throws java.util.NoSuchElementException 없는 게임이면 (404-1로 응답)
     * @throws ServiceException                 게임 주인이 아니면 403-3, 그 게임에 같은 코드의 상품이 있으면 409-6
     */
    @Transactional
    public Product registerGameProduct(Member actor, long gameAppId, String code, String name, long price) {
        // 같은 코드를 동시에 등록해도 한 번에 하나씩 처리되게 게임 행을 잠근다. (비밀키 등록과 같은 방식)
        GameApp gameApp = gameAppRepository.findWithLockById(gameAppId).get();
        gameApp.checkOwner(actor);

        return save(Product.ofGame(gameApp, code, name, price));
    }

    /**
     * 주인이 자기 게임에 등록한 상품을 먼저 등록한 순서로 본다.
     *
     * @throws java.util.NoSuchElementException 없는 게임이면 (404-1로 응답)
     * @throws ServiceException                 게임 주인이 아니면 403-3
     */
    @Transactional(readOnly = true)
    public List<Product> findMyGameProducts(Member actor, long gameAppId) {
        gameAppRepository.findById(gameAppId).get().checkOwner(actor);

        return productRepository.findByGameAppIdOrderById(gameAppId);
    }

    /**
     * 플랫폼 상품을 등록한다. 운영자만 부를 수 있게 컨트롤러 주소(/api/v1/adm/**)에서 막는다.
     *
     * @throws ServiceException 같은 코드의 플랫폼 상품이 있으면 409-6
     */
    @Transactional
    public Product registerPlatformProduct(String code, String name, long price) {
        return save(Product.ofPlatform(code, name, price));
    }

    /** 그 게임에 등록된 상품. 방 서버가 방을 열 때 읽어 스크립트의 market과 구매 확인 창에 쓴다. */
    @Transactional(readOnly = true)
    public List<Product> findGameProducts(long gameAppId) {
        return productRepository.findByGameAppId(gameAppId);
    }

    private Product save(Product product) {
        if (productRepository.existsByGameAppIdAndCode(product.getGameAppId(), product.getCode()))
            throw duplicateCode();

        try {
            // 플랫폼 상품은 잠글 게임 행이 없어서, 위 확인을 동시에 통과한 두 요청이 여기까지 올 수 있다.
            // 그때는 유니크 제약이 막는다. 제약 위반을 바로 알 수 있게 여기서 DB에 보낸다.
            return productRepository.saveAndFlush(product);
        } catch (DataIntegrityViolationException e) {
            // 코드 유니크 제약 위반일 때만 409-6으로 바꾸고, 다른 무결성 오류는 그대로 올린다.
            // 모두 409-6으로 바꾸면 다른 문제(NOT NULL, 길이 초과 등)가 "중복 코드"로 가려진다.
            if (isCodeUniqueViolation(e)) throw duplicateCode();
            throw e;
        }
    }

    /**
     * 예외 원인 중에 (game_app_id, code) 유니크 제약 위반이 있는지 확인한다.
     * DB마다 제약 이름 표기가 달라(H2는 대문자와 인덱스 정보를 덧붙임) 대소문자 무시 포함 여부로 본다.
     * (VocabularyService.isMemberWordUniqueViolation과 같은 방식)
     */
    static boolean isCodeUniqueViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve
                    && cve.getConstraintName() != null
                    && cve.getConstraintName().toLowerCase(Locale.ROOT).contains(Product.UK_GAME_APP_CODE))
                return true;
        }

        return false;
    }

    private static ServiceException duplicateCode() {
        return new ServiceException("409-6", "이미 등록한 상품 코드입니다.");
    }
}
