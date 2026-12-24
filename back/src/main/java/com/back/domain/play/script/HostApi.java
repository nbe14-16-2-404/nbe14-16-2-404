package com.back.domain.play.script;

import com.back.standard.util.Chosung;
import com.back.standard.util.DueumRule;
import org.graalvm.polyglot.HostAccess;

/**
 * 회원 스크립트(JS)가 플랫폼(Java)에 부탁할 수 있는 일의 전부.
 *
 * <p>GraalJS 샌드박스(SandboxPolicy.CONSTRAINED)에서는 @HostAccess.Export 를 붙인 메서드만 JS 에서 부를 수 있다.
 * 그리고 이 객체는 runtime.js 의 클로저 안에 숨겨져서, 회원 코드는 직접 만질 수도 없다.
 * 회원 코드는 runtime.js 가 만든 workspace / players / after ... 같은 친절한 API 만 본다.
 *
 * <p>주고받는 값은 문자열·숫자·불리언뿐이다. 객체는 JSON 문자열로 넘긴다.
 * Java 객체를 JS 에 직접 넘기지 않으니 샌드박스 밖으로 새는 길이 없다.
 */
public final class HostApi {

    /** 실제 일을 하는 쪽. Room 이 구현한다 */
    public interface Target {
        void setPart(String id, String key, String valueJson);

        String createPart(String partJson);

        void destroyPart(String id);

        /** 블록을 지금 자리에서 그 자리까지 천천히 옮기기 시작한다. 도착하면 "moved" 이벤트({ids: [블록 id]})로 알린다. 이미 움직이고 있으면 앞의 이동은 알리지 않고 버린다 */
        void movePart(String id, String positionJson, double seconds);

        /** 블록의 지금 자리. 움직이는 동안에는 스크립트 쪽 사본이 낡아서 물어본다 */
        String partPosition(String id);

        /** 스크립트가 이 블록의 클릭을 받기 시작했다. 클릭하면 "click" 이벤트({playerId, partId})를 보낸다 */
        void setClickable(String id);

        /** 스크립트가 이 키(대문자나 숫자 한 글자)를 받기 시작했다. 누르면 "key" 이벤트({playerId, key})를 보낸다 */
        void listenKey(String key);

        /** 받는 키가 무엇을 하는지 플레이 화면에 보여 줄 설명을 정한다. 빈 글자나 빈칸뿐이면 설명을 지운다 */
        void setKeyLabel(String key, String label);

        /** 이 플레이어에게만 보일 키 설명을 정한다. 빈 글자나 빈칸뿐이면 숨기고, null 이면 다시 모두의 설명을 따른다 */
        void setPlayerKeyLabel(String playerId, String key, String label);

        String playerPosition(String playerId);

        void respawn(String playerId);

        /** 되살아날 자리. positionJson 이 null 이면 시작 지점 */
        void setRespawnPosition(String playerId, String positionJson);

        /** 이 플레이어의 걷는 속도와 뛰어오르는 힘, Space 를 일찍 떼면 낮게 뛰는지. 실제로 움직이는 것은 화면이라 화면에 알려 준다 */
        void setMovement(String playerId, double walkSpeed, double jumpPower, boolean variableJump);

        /** 위로 튕긴다. power 는 뛰어오르는 힘과 같은 단위 */
        void launchPlayer(String playerId, double power);

        /** 이 플레이어 화면 위쪽에 계속 떠 있는 글자. @return 길이와 줄 수를 넘는 부분을 자른 값 */
        String setScreenText(String playerId, String text);

        /** 화면에 질문과 버튼을 띄운다. 앞의 질문은 바뀐다. 누르면 "answer" 이벤트({playerId, id, choice})를 보낸다. choice 는 0부터 센 순서다. @return 앞의 질문에 이미 눌렀지만 아직 알리지 않은 답. 없으면 -1 */
        int ask(String playerId, int askId, String question, String choicesJson);

        /** 시간이 끝나 질문을 닫는다. @return 이미 눌렀지만 아직 "answer" 로 알리지 않은 답. 없으면 -1 */
        int closeQuestion(String playerId);

        void message(String playerId, String text);

        /** 캐릭터의 색. "#rrggbb" */
        void setPlayerColor(String playerId, String color);

        /** 캐릭터의 투명도. 0(보임)~1(안 보임) */
        void setPlayerTransparency(String playerId, double transparency);

        void setPlayerScale(String playerId, double scale);

        void broadcast(String text);

        void setStat(String playerId, String key, String valueJson);

        void setTimer(int timerId, double delayMs, boolean repeat);

        void clearTimer(int timerId);

        String storeGet(String key);

        String storeSet(String key, String valueJson);

        void storeRemove(String key);

        void log(String level, String text);

        void teleportPlayer(String playerId, String positionJson);

        boolean hasSecret(String name);

        /** 외부 요청 시작. 결과는 나중에 "fetch" 이벤트로 온다. @return 바로 거절하면 이유, 아니면 null */
        String fetch(int requestId, String url, String optionsJson);

        /** 단어장 저장 시작. 결과는 나중에 "vocabulary" 이벤트({id, error})로 온다. 성공이면 error가 없다. @return 바로 거절하면 이유, 아니면 null */
        String saveToVocabulary(int requestId, String playerId, String word);

        /** 사전 명사 확인 시작. 결과는 나중에 "noun" 이벤트({id, noun} 또는 {id, error})로 온다. @return 바로 거절하면 이유, 아니면 null */
        String checkNoun(int requestId, String word);

        /** 사전 명사 고르기 시작. 결과는 나중에 "randomNoun" 이벤트({id, word} 또는 {id, error})로 온다. 고를 단어가 없으면 word가 없다. @return 바로 거절하면 이유, 아니면 null */
        String randomNoun(int requestId, String firstChar, int maxLength);

        /** 이 게임의 주인이 등록한 상품인지. 스크립트가 방 루프에서 제한 없이 부를 수 있으므로 DB를 읽지 말고, 방을 열 때 읽어 둔 목록으로 답한다 */
        boolean hasProduct(String code);

        /**
         * 플레이어 화면에 플랫폼의 구매 확인 창을 띄운다. 여기서 코인을 빼면 안 된다. 결제는 사용자가 창에서 직접 눌러야 한다.
         * 이미 가진 상품은 "join" 이벤트의 owned(코드 배열)로 알려준다. 상품은 한 번만 살 수 있다. (여러 번 사는 소모성 상품은 없다)
         *
         * 구매가 끝나면 방은 회원 번호로 알림을 받아, 그 회원의 지금 접속 모두에 "purchase" 이벤트({playerId, code})를 하나씩 보낸다.
         * 플레이어 번호는 접속할 때마다 바뀌므로, 창을 띄울 때의 번호로 보내면 그 사이 다시 들어온 사람이 알림을 놓친다.
         * owned 를 읽은 뒤 방에 들어오기 전에 끝난 구매도 빠지지 않아야 한다. 같은 상품의 알림은 여러 번 보내도 된다.
         *
         * 창이 열려 있는 동안에는 새 창으로 바꾸지 말고 이유를 돌려준다. 고민하는 사이 다른 상품으로 바뀌면 잘못 살 수 있다.
         * 닫은 직후에도 잠시 막는다. 스크립트가 시계(Date.now)를 바꿔 피할 수 없게 runtime.js 가 아니라 구현하는 쪽에서 센다.
         *
         * runtime.js 의 검사는 스크립트가 내장 기능을 바꿔 피할 수 있다. 방에 있는 플레이어인지, 등록된 상품인지,
         * 이미 가졌는지를 구현하는 쪽에서도 확인해야 한다.
         *
         * @return 창을 띄웠으면 null, 아니면 이유 (예: 이미 가진 상품)
         */
        String promptPurchase(String playerId, String code);
    }

    private final Target target;

    public HostApi(Target target) {
        this.target = target;
    }

    @HostAccess.Export
    public void setPart(String id, String key, String valueJson) {
        target.setPart(id, key, valueJson);
    }

    @HostAccess.Export
    public String createPart(String partJson) {
        return target.createPart(partJson);
    }

    @HostAccess.Export
    public void destroyPart(String id) {
        target.destroyPart(id);
    }

    @HostAccess.Export
    public void movePart(String id, String positionJson, double seconds) {
        target.movePart(id, positionJson, seconds);
    }

    @HostAccess.Export
    public String partPosition(String id) {
        return target.partPosition(id);
    }

    @HostAccess.Export
    public void setClickable(String id) {
        target.setClickable(id);
    }

    @HostAccess.Export
    public void listenKey(String key) {
        target.listenKey(key);
    }

    @HostAccess.Export
    public void setKeyLabel(String key, String label) {
        target.setKeyLabel(key, label);
    }

    @HostAccess.Export
    public void setPlayerKeyLabel(String playerId, String key, String label) {
        target.setPlayerKeyLabel(playerId, key, label);
    }

    @HostAccess.Export
    public String playerPosition(String playerId) {
        return target.playerPosition(playerId);
    }

    @HostAccess.Export
    public void respawn(String playerId) {
        target.respawn(playerId);
    }

    @HostAccess.Export
    public void setRespawnPosition(String playerId, String positionJson) {
        target.setRespawnPosition(playerId, positionJson);
    }

    @HostAccess.Export
    public void setMovement(String playerId, double walkSpeed, double jumpPower, boolean variableJump) {
        target.setMovement(playerId, walkSpeed, jumpPower, variableJump);
    }

    @HostAccess.Export
    public void launchPlayer(String playerId, double power) {
        target.launchPlayer(playerId, power);
    }

    @HostAccess.Export
    public String setScreenText(String playerId, String text) {
        return target.setScreenText(playerId, text);
    }

    @HostAccess.Export
    public int ask(String playerId, int askId, String question, String choicesJson) {
        return target.ask(playerId, askId, question, choicesJson);
    }

    @HostAccess.Export
    public int closeQuestion(String playerId) {
        return target.closeQuestion(playerId);
    }

    @HostAccess.Export
    public void message(String playerId, String text) {
        target.message(playerId, text);
    }

    @HostAccess.Export
    public void setPlayerColor(String playerId, String color) {
        target.setPlayerColor(playerId, color);
    }

    @HostAccess.Export
    public void setPlayerTransparency(String playerId, double transparency) {
        target.setPlayerTransparency(playerId, transparency);
    }

    @HostAccess.Export
    public void setPlayerScale(String playerId, double scale) {
        target.setPlayerScale(playerId, scale);
    }

    @HostAccess.Export
    public void broadcast(String text) {
        target.broadcast(text);
    }

    @HostAccess.Export
    public void setStat(String playerId, String key, String valueJson) {
        target.setStat(playerId, key, valueJson);
    }

    @HostAccess.Export
    public void setTimer(int timerId, double delayMs, boolean repeat) {
        target.setTimer(timerId, delayMs, repeat);
    }

    @HostAccess.Export
    public void clearTimer(int timerId) {
        target.clearTimer(timerId);
    }

    @HostAccess.Export
    public String storeGet(String key) {
        return target.storeGet(key);
    }

    @HostAccess.Export
    public String storeSet(String key, String valueJson) {
        return target.storeSet(key, valueJson);
    }

    @HostAccess.Export
    public void storeRemove(String key) {
        target.storeRemove(key);
    }

    @HostAccess.Export
    public void log(String level, String text) {
        target.log(level, text);
    }

    @HostAccess.Export
    public void teleportPlayer(String playerId, String positionJson) {
        target.teleportPlayer(playerId, positionJson);
    }

    @HostAccess.Export
    public boolean hasSecret(String name) {
        return target.hasSecret(name);
    }

    @HostAccess.Export
    public String fetch(int requestId, String url, String optionsJson) {
        return target.fetch(requestId, url, optionsJson);
    }

    @HostAccess.Export
    public String saveToVocabulary(int requestId, String playerId, String word) {
        return target.saveToVocabulary(requestId, playerId, word);
    }

    @HostAccess.Export
    public String checkNoun(int requestId, String word) {
        return target.checkNoun(requestId, word);
    }

    @HostAccess.Export
    public String randomNoun(int requestId, String firstChar, int maxLength) {
        return target.randomNoun(requestId, firstChar, maxLength);
    }

    @HostAccess.Export
    public boolean hasProduct(String code) {
        return target.hasProduct(code);
    }

    @HostAccess.Export
    public String promptPurchase(String playerId, String code) {
        return target.promptPurchase(playerId, code);
    }

    // ---------- 한국어 ----------
    // 방과 상관없는 계산이라 Target 을 거치지 않는다. v1 끝말잇기와 같은 코드를 불러서 규칙이 서로 달라지지 않게 한다.

    /** @param lastChar 한 글자. @return 이을 수 있는 첫 글자들을 붙인 문자열 (력 → "력역") */
    @HostAccess.Export
    public String allowedFirstChars(String lastChar) {
        StringBuilder result = new StringBuilder();
        DueumRule.allowedFirstChars(lastChar.charAt(0)).forEach(result::append);
        return result.toString();
    }

    @HostAccess.Export
    public String chosung(String word) {
        return Chosung.extract(word);
    }
}
