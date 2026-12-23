package com.back.domain.play.config;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PlayDevInitDataTest {
    @Autowired
    AutowireCapableBeanFactory beanFactory;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameAppRepository gameAppRepository;
    @Autowired
    GameSampleService gameSampleService;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    MemberService memberService;

    PlayDevInitData initData;
    Member admin;
    String title;

    @BeforeEach
    void setUp() {
        initData = beanFactory.createBean(PlayDevInitData.class); // dev 프로필에서만 등록되는 빈이라 직접 만든다
        admin = memberService.findByUsername("admin").get();
        title = gameSampleService.load("fade-obby").title();
    }

    @Test
    @DisplayName("서버를 여러 번 켜도 샘플 게임의 체크포인트 이용권은 하나만 등록된다")
    void t1() {
        initData.seedSamples();
        initData.seedSamples();

        assertThat(productsOf(admin)).extracting(Product::getCode, Product::getPrice)
                .containsExactly(tuple("CHECKPOINT", 50L));
    }

    @Test
    @DisplayName("샘플 게임이 이미 있는 DB에도 이용권이 등록된다")
    void t2() {
        gameAppService.create(admin, title, "", Place.template("3d"));

        initData.seedSamples();

        assertThat(productsOf(admin)).extracting(Product::getCode).containsExactly("CHECKPOINT");
    }

    @Test
    @DisplayName("회원이 같은 제목의 게임을 만들어 둬도 서버는 켜지고, 그 게임에는 등록하지 않는다")
    void t3() {
        Member user = memberService.findByUsername("user1").get();
        gameAppService.create(user, title, "", Place.template("3d"));

        initData.seedSamples();

        assertThat(productsOf(user)).isEmpty();
    }

    private List<Product> productsOf(Member owner) {
        GameApp gameApp = gameAppRepository.findFirstByOwnerIdAndTitleOrderById(owner.getId(), title).get();
        return productRepository.findByGameAppId(gameApp.getId());
    }
}
