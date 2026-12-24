package com.back.domain.play.config;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.sample.GameSample;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.repository.ProductRepository;
import com.back.domain.shop.product.service.ProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 개발 환경에서 데모의 샘플 게임 4개를 admin의 게임으로 넣고 발행한다. 같은 제목이 있으면 건너뛴다.
 * 오비 게임이 파는 체크포인트 이용권도 등록한다. 게임이 이미 있는 DB에도 상품만 따로 들어간다.
 * 회원 샘플(NotProdInitData의 ApplicationRunner)이 먼저 들어가야 해서, 그 뒤에 오는 ApplicationReadyEvent에서 실행한다.
 */
@Profile("dev")
@Component
@RequiredArgsConstructor
public class PlayDevInitData {
    private static final List<String> SAMPLES = List.of("fade-obby", "coin-jump-2d", "word-chain", "lava-jump");
    /** fade-obby.server.js 의 PASS 와 같아야 한다 */
    private static final String CHECKPOINT_PASS = "CHECKPOINT";

    private final GameAppService gameAppService;
    private final GameAppRepository gameAppRepository;
    private final MemberService memberService;
    private final GameSampleService gameSampleService;
    private final ProductRepository productRepository;
    private final ProductService productService;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedSamples() {
        Member admin = memberService.findByUsername("admin").orElse(null);
        if (admin == null) return;

        for (String name : SAMPLES) {
            GameSample sample = gameSampleService.load(name);
            if (gameAppRepository.existsByTitle(sample.title())) continue;

            GameApp gameApp = gameAppService.create(
                    admin, sample.title(), sample.description(), sample.allowedHosts(), sample.place());
            gameAppService.publish(admin, gameApp.getId());
        }

        seedCheckpointPass(admin);
    }

    private void seedCheckpointPass(Member admin) {
        // 회원이 같은 제목의 게임을 만들었을 수 있어 admin의 게임만 찾는다
        gameAppRepository.findFirstByOwnerIdAndTitleOrderById(admin.getId(), gameSampleService.load("fade-obby").title())
                .filter(gameApp -> !productRepository.existsByGameAppIdAndCode(gameApp.getId(), CHECKPOINT_PASS))
                .ifPresent(gameApp -> productService.registerGameProduct(
                        admin, gameApp.getId(), CHECKPOINT_PASS, "체크포인트 이용권", 50));
    }
}
