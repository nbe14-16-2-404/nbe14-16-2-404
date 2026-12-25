package com.back.domain.play.room;

import static com.back.domain.play.room.Geometry.sq;
import static com.back.domain.play.room.Geometry.vec;

import com.back.domain.play.game.place.Part;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 방에 들어와 있는 플레이어 한 명. 방의 loop 스레드에서만 쓴다 */
final class PlayerState {

    /** 화면에 보낸 크기를 몇 개까지 기억할지. 크기를 틱마다 바꿔도 5초 늦은 답까지 알아본다 */
    private static final int MAX_SENT_SCALES = 100;
    /** 타고 있는 발판의 자리가 화면과 서버에서 이보다 다르면 탄 것으로 보지 않는다 */
    private static final double MAX_RIDING_GAP = 8;

    String id;
    String name;
    String color;
    /** 화면에 보낸(보낼) 투명도. 0 이면 보이고 1 이면 안 보인다 */
    double transparency;
    /** 스크립트가 정한 크기(배) */
    double scale = 1;
    /** 화면에 보낸 크기를 보낸 순서대로. 화면이 답한 것보다 오래된 것은 지운다. 마지막 것은 늘 남는다 */
    final List<Double> sentScales = new ArrayList<>(List.of(1.0));
    /** 화면이 지금 쓰는 크기. 닿음 판정과 다른 사람 화면은 이 크기를 쓴다 */
    double bodyScale = 1;
    Outbox outbox;
    double[] pos;
    final MovePath path = new MovePath();
    /** 이 사람의 닿음을 마지막으로 판정한 때. TouchDetector 만 쓴다 */
    int touchTurn;
    double yaw;
    /** 텔레포트 번호. 클라이언트가 보낸 위치의 n 과 다르면 옛 위치라서 버린다 */
    int seq;
    /** 이동 검사. 입장·텔레포트 때 초기화하고, 위치 메시지마다 움직인 거리만큼 쓴다 */
    final MoveBudget move = new MoveBudget(Room.MAX_SPEED, Room.MOVE_SLACK);
    long nextChatAt = Long.MIN_VALUE;
    /** 움직이는 발판 위에 서 있으면 그 발판. 아니면 null */
    Riding riding;
    /** 이때까지 새 위치가 오지 않으면 발판에서 내린 것으로 본다. 탭을 숨기면 위치가 오지 않는다 */
    long ridingUntil;
    /** 아직 화면에 보내지 않은 속도 바꾸기 메시지. 없으면 null */
    ObjectNode newMovement;
    /** 아직 화면에 보내지 않은 튕기는 힘. 없으면 0 */
    double newLaunch;
    /** 답을 기다리는 질문. 없으면 null */
    Question question;
    /** 질문에 고른 답. 아직 스크립트에 알리지 않은 것만 있다. 없으면 null */
    Integer answer;
    /** 아직 화면에 보내지 않은 질문 메시지. 없으면 null */
    ObjectNode newQuestion;
    /** 화면 위쪽에 떠 있는 글자와, 그중 마지막으로 화면에 보낸 값 */
    String screenText = "";
    String sentScreenText = "";
    /** 키 → 이 플레이어에게만 보일 설명. 빈 글자면 숨긴다. 들어 있지 않은 키는 모두의 설명을 따른다 */
    final Map<String, String> keyLabels = new HashMap<>();
    boolean keyLabelsDirty;
    /** 마지막으로 화면에 보낸 키 설명 전체 */
    ArrayNode sentKeyLabels;
    long nextClickAt = Long.MIN_VALUE;
    /** 키 → 그 키를 다시 받는 시각. 스크립트가 받는 키만 들어간다 */
    final Map<String, Long> nextKeyAt = new HashMap<>();
    /** 답을 받지 못한 ping 수. 무엇이든 받으면 0 으로 되돌린다 */
    int missedPings;
    /** 스크립트가 정한 되살아날 자리. 없으면 null 이고 시작 지점에서 되살아난다 */
    double[] respawnPosition;
    /** 되살아났는데 아직 스크립트에 알리지 않았는지 */
    boolean respawned;
    /** touch 를 보냈고 아직 touchEnded 를 보내지 않은 블록. 순간이동해도 비우지 않아야 다음 틱에 끝을 알린다 */
    Set<String> touching = new HashSet<>();
    Map<String, JsonNode> stats = new LinkedHashMap<>();
    /** 가진 이 게임 상품의 코드 */
    final Set<String> owned = new HashSet<>();
    /** 화면에 구매 확인 창이 떠 있는지 */
    boolean purchaseOpen;
    long nextPurchaseAt = Long.MIN_VALUE;

    /** 지금 크기에서 캐릭터 상자의 반 크기 */
    double[] half() {
        return new double[] {Room.PLAYER_HALF[0] * bodyScale, Room.PLAYER_HALF[1] * bodyScale, Room.PLAYER_HALF[2] * bodyScale};
    }

    /** 질문이 끝나거나 바뀔 때, 이미 눌렀지만 스크립트에 알리지 않은 답을 꺼낸다. 방이 입력을 쉬는 동안에도 누른 답을 버리지 않으려는 것이다. 없으면 -1 */
    int takeAnswer() {
        int taken = answer == null ? -1 : answer;
        answer = null;
        return taken;
    }

    /**
     * 화면이 위치와 함께 보낸, 지금 쓰는 캐릭터 크기. 스크립트가 크기를 바꿔도 자리가 좁으면 화면은 바로 커지지 않는다.
     * 화면에 보낸 크기와, 자리가 없을 때 돌아가는 처음 크기(1)만 받는다. 다른 값이면 지금 크기를 그대로 쓴다.
     * 크기를 서서히 바꾸면 답이 오기 전에 다음 크기로 바뀌므로, 마지막 것만이 아니라 보낸 것을 모두 기억해 견준다.
     */
    double acceptBodyScale(double reported) {
        int sent = sentScales.indexOf(reported);
        if (sent >= 0) sentScales.subList(0, sent).clear(); // 화면은 그보다 전의 크기로 돌아가지 않는다
        return sent >= 0 || reported == 1 ? reported : bodyScale;
    }

    /** 정한 크기 중 아직 화면에 보내지 않은 것이 있으면 보낸 것으로 적고 true */
    boolean takeNewScale() {
        if (scale == sentScales.getLast()) return false;
        if (sentScales.size() == MAX_SENT_SCALES) sentScales.removeFirst();
        sentScales.add(scale);
        return true;
    }

    /**
     * 화면이 보낸 발판과 그 위의 자리를 다른 사람에게 알려도 되는지. 화면의 발판은 서버보다 조금 늦으므로 그만큼의 차이는 받는다.
     * 많이 다르면 발판이 순간이동했거나 거짓 값이다. 보내면 다른 사람 화면에서 캐릭터가 엉뚱한 곳에 보인다.
     */
    boolean isRiding(Map<String, Part> parts, long now) {
        if (riding == null || now > ridingUntil) return false;
        Part part = parts.get(riding.partId);
        if (part == null) return false;
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += sq(part.position[i] + riding.offset[i] - pos[i]);
        return sum <= sq(MAX_RIDING_GAP);
    }

    /** 답을 기다리는 질문 */
    record Question(int id, int choiceCount) {}

    /** 타고 있는 발판과, 발판의 중심에서 본 캐릭터의 자리 */
    record Riding(String partId, double[] offset) {

        /** 화면이 보낸 값. 발판 위가 아니거나 잘못된 값이면 null */
        static Riding read(JsonNode on) {
            double[] offset = vec(on.path("o"), null);
            if (offset == null) return null;
            for (double v : offset) if (!Double.isFinite(v)) return null;
            return new Riding(on.path("id").asString(""), offset);
        }
    }
}
