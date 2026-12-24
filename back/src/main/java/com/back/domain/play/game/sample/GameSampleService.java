package com.back.domain.play.game.sample;

import com.back.domain.play.game.dto.GameTemplateDto;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 샘플 게임 파일을 읽는다. 새 게임의 템플릿과 개발용 샘플 데이터가 함께 쓴다.
 * <p>
 * DB에 있는 게임이 아니라 파일을 원본으로 쓴다. 운영 DB에는 샘플 게임이 없고,
 * 부를 때마다 파일에서 새로 읽으므로 복사본을 고쳐도 원본이 바뀔 수 없다.
 */
@Service
@RequiredArgsConstructor
public class GameSampleService {
    /** 새 게임을 만들 때 고를 수 있는 샘플. 추가하려면 {이름}.json을 넣고 여기에 이름을 적는다. */
    private static final List<String> TEMPLATES = List.of("word-chain", "lava-jump");

    private final ObjectMapper objectMapper;

    public List<GameTemplateDto> findTemplates() {
        return TEMPLATES.stream().map(name -> new GameTemplateDto(name, load(name))).toList();
    }

    /** 템플릿으로 공개한 샘플만 읽는다. 회원이 보낸 이름이므로 목록에 없으면 파일을 찾지 않고 400-1. */
    public GameSample findTemplate(String name) {
        if (!TEMPLATES.contains(name))
            throw new ServiceException("400-1", "없는 템플릿입니다: " + name);
        return load(name);
    }

    public GameSample load(String name) {
        GameSample sample = objectMapper.readValue(read(name + ".json"), GameSample.class);
        // 긴 스크립트는 읽기 쉽게 별도 .js 파일로 둔다
        if (sample.scriptFile() != null) sample.place().script = read(sample.scriptFile());
        return sample;
    }

    private static String read(String file) {
        try {
            return new ClassPathResource("play/samples/" + file).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
