package com.back.domain.play.room;

import com.back.domain.play.http.HttpGateway;
import com.back.domain.play.vocabulary.PlayVocabularyService;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 스크립트가 부탁한, 기다려야 하는 일(외부 요청, 사전 확인, 단어장 저장).
 * 다른 스레드(가상 스레드)에서 기다리고, 끝나면 결과를 방 루프에 작업으로 넣는다.
 * 그래서 응답이 5초 걸려도 게임(틱)은 멈추지 않고, 스크립트는 여전히 방 스레드에서만 실행된다.
 *
 * <p>메서드와 대기 수는 방의 loop 스레드에서만 쓴다. 다른 스레드에서 끝난 결과는 onLoop 로 들어온다.
 *
 * <p>부탁하는 메서드는 모두 받아들이지 못한 이유를 돌려준다. 받아들였으면 null
 */
final class ScriptRequests {

    static final int MAX_PENDING_FETCHES = 10;
    /** 방에 있는 모두가 한꺼번에 저장해도 넉넉한 값. 스크립트가 반복문으로 불러도 요청이 끝없이 쌓이지 않게 한다 */
    static final int MAX_PENDING_SAVES = 20;
    /** 단어장 저장과 같은 이유로 막는다. 사전 확인과 단어 고르기(korean.isNoun, randomNoun)를 합쳐 센다. 끝말잇기처럼 한 번에 한 단어씩 묻는 게임에는 넉넉하다 */
    static final int MAX_PENDING_NOUN_CHECKS = 20;

    private final Executor loop;
    private final HttpGateway gateway;
    private final HttpGateway.Grant grant;
    private final PlayVocabularyService vocabularyService;
    private final ObjectMapper mapper;
    /** 스크립트에 이벤트를 보낸다 (종류, 내용) */
    private final BiConsumer<String, ObjectNode> dispatch;
    private int pendingFetches;
    private int pendingSaves;
    private int pendingNounChecks;

    ScriptRequests(Executor loop, HttpGateway gateway, HttpGateway.Grant grant, PlayVocabularyService vocabularyService,
                   ObjectMapper mapper, BiConsumer<String, ObjectNode> dispatch) {
        this.loop = loop;
        this.gateway = gateway;
        this.grant = grant;
        this.vocabularyService = vocabularyService;
        this.mapper = mapper;
        this.dispatch = dispatch;
    }

    String fetch(int requestId, String url, String optionsJson) {
        if (pendingFetches >= MAX_PENDING_FETCHES) return "동시에 보낼 수 있는 외부 요청 수(" + MAX_PENDING_FETCHES + ")를 넘었습니다";
        pendingFetches++;
        gateway.fetch(grant, url, optionsJson, result -> onLoop(() -> {
            pendingFetches--;
            ObjectNode e = resultOf(requestId, result.error());
            if (result.error() == null) e.put("response", result.responseJson());
            dispatch.accept("fetch", e);
        }));
        return null;
    }

    String saveToVocabulary(int requestId, Long memberId, String word) {
        if (pendingSaves >= MAX_PENDING_SAVES) return "동시에 저장할 수 있는 단어 수(" + MAX_PENDING_SAVES + ")를 넘었습니다";
        pendingSaves++;
        vocabularyService.save(grant.gameId(), memberId, word, error -> onLoop(() -> {
            pendingSaves--;
            dispatch.accept("vocabulary", resultOf(requestId, error));
        }));
        return null;
    }

    String checkNoun(int requestId, String word) {
        if (pendingNounChecks >= MAX_PENDING_NOUN_CHECKS) return tooManyNounChecks();
        pendingNounChecks++;
        vocabularyService.checkNoun(grant.gameId(), word, result -> onLoop(() -> {
            pendingNounChecks--;
            ObjectNode e = resultOf(requestId, result.error());
            if (result.error() == null) e.put("noun", result.noun());
            dispatch.accept("noun", e);
        }));
        return null;
    }

    /** 기다리는 수는 사전 확인과 합쳐 센다 */
    String randomNoun(int requestId, String firstChar, int maxLength) {
        if (firstChar.length() != 1) return "첫 글자는 한 글자여야 합니다";
        if (pendingNounChecks >= MAX_PENDING_NOUN_CHECKS) return tooManyNounChecks();
        pendingNounChecks++;
        vocabularyService.randomNoun(grant.gameId(), firstChar.charAt(0), maxLength, result -> onLoop(() -> {
            pendingNounChecks--;
            ObjectNode e = resultOf(requestId, result.error());
            if (result.error() == null && result.word() != null) e.put("word", result.word());
            dispatch.accept("randomNoun", e);
        }));
        return null;
    }

    private static String tooManyNounChecks() {
        return "동시에 확인할 수 있는 단어 수(" + MAX_PENDING_NOUN_CHECKS + ")를 넘었습니다";
    }

    private ObjectNode resultOf(int requestId, String error) {
        ObjectNode e = mapper.createObjectNode().put("id", requestId);
        if (error != null) e.put("error", error);
        return e;
    }

    private void onLoop(Runnable task) {
        try {
            loop.execute(task);
        } catch (RejectedExecutionException ignored) {
            // 그 사이 방이 닫힘
        }
    }
}
