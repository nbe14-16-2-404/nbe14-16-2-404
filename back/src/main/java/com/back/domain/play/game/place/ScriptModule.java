package com.back.domain.play.game.place;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * server.js 에서 require('이름')으로 불러다 쓰는 코드 한 벌. 로블록스의 ModuleScript 에 해당한다.
 *
 * @param code 요청에서 빠졌으면 null이고, 그런 모듈은 저장하지 않는다(GameAppService). 빈 모듈은 "" 이다
 */
public record ScriptModule(String name, String code) {
    /** 오류에 "이름.js:줄"로 나오므로 공백이나 기호를 막는다 */
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_-]{1,40}");
    /** 플랫폼이 쓰는 파일 이름. 겹치면 오류가 난 곳을 구별할 수 없다 */
    private static final Set<String> RESERVED = Set.of("server", "runtime");

    public ScriptModule {
        // 한글은 같은 글자도 조합 방식이 다를 수 있어, require 로 찾을 수 있게 하나로 맞춘다
        name = name == null ? "" : Normalizer.normalize(name.strip(), Normalizer.Form.NFC);
    }

    public boolean hasValidName() {
        return NAME.matcher(name).matches() && !RESERVED.contains(name.toLowerCase(Locale.ROOT));
    }
}
