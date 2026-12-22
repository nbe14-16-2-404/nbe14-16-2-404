package com.back.domain.play.config;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.service.GameAppService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 개발 환경에서 데모의 샘플 게임 3개를 admin의 게임으로 넣고 발행한다. 같은 제목이 있으면 건너뛴다.
 * 회원 샘플(NotProdInitData의 ApplicationRunner)이 먼저 들어가야 해서, 그 뒤에 오는 ApplicationReadyEvent에서 실행한다.
 */
@Profile("dev")
@Component
@RequiredArgsConstructor
public class PlayDevInitData {
    private static final List<String> SAMPLES = List.of("fade-obby.json", "coin-jump-2d.json", "word-chain.json");

    private final GameAppService gameAppService;
    private final GameAppRepository gameAppRepository;
    private final MemberService memberService;
    private final ObjectMapper objectMapper;

    record Sample(String title, String description, Place place, List<String> allowedHosts, String scriptFile) {
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedSamples() throws IOException {
        Member admin = memberService.findByUsername("admin").orElse(null);
        if (admin == null) return;

        for (String file : SAMPLES) {
            Sample sample = objectMapper.readValue(read(file), Sample.class);
            if (gameAppRepository.existsByTitle(sample.title())) continue;

            Place place = sample.place();
            // 긴 스크립트는 읽기 쉽게 별도 .js 파일로 둔다
            if (sample.scriptFile() != null) place.script = read(sample.scriptFile());

            GameApp gameApp = gameAppService.create(admin, sample.title(), sample.description(), place);
            gameAppService.saveDraft(admin, gameApp.getId(), sample.title(), sample.description(),
                    sample.allowedHosts() == null ? List.of() : sample.allowedHosts(), place);
            gameAppService.publish(admin, gameApp.getId());
        }
    }

    private static String read(String file) throws IOException {
        return new ClassPathResource("play/samples/" + file).getContentAsString(StandardCharsets.UTF_8);
    }
}
