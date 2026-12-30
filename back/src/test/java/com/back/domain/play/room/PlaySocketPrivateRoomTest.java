package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.place.Place;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

/** 방 코드로 들어가는 비공개 방 */
class PlaySocketPrivateRoomTest extends PlaySocketTestBase {
    @Test
    @DisplayName("비공개 방 만들기: 6자리 코드를 주고, 같은 회원이 같은 게임에 다시 만들면 같은 방을, 다른 회원에게는 새 방을 준다")
    void t48() {
        Member other = memberService.findByUsername("user2").get();
        privateRoomGrace(3000);

        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());

        assertThat(room.code()).hasSize(RoomManager.ROOM_CODE_LENGTH);
        assertThat(room.code().chars().allMatch(c -> RoomManager.ROOM_CODE_CHARS.indexOf(c) >= 0)).isTrue();
        assertThat(room.roomId()).startsWith(gameId + ":v1:p");
        assertThat(roomManager.createPrivateRoom(gameId, owner.getId())).isEqualTo(room);
        RoomManager.PrivateRoom otherRoom = roomManager.createPrivateRoom(gameId, other.getId());
        assertThat(otherRoom.code()).isNotEqualTo(room.code());
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);

        // 코드는 대소문자를 가리지 않는다. 다른 게임의 코드나 없는 코드는 찾지 못한다
        assertThat(roomManager.checkPrivateRoom(gameId, room.code().toLowerCase(), 12))
                .isEqualTo(new RoomManager.PrivateRoomCheck(RoomManager.PrivateRoomCheck.Result.OK, room.roomId()));
        assertThat(roomManager.checkPrivateRoom(createGame(true), room.code(), 12).result())
                .isEqualTo(RoomManager.PrivateRoomCheck.Result.NOT_FOUND);
        assertThat(roomManager.checkPrivateRoom(gameId, "ZZZZZZ", 12).result()).isEqualTo(RoomManager.PrivateRoomCheck.Result.NOT_FOUND);
        // 발행 전 게임에는 만들 수 없다
        assertThatThrownBy(() -> roomManager.createPrivateRoom(createGame(false), owner.getId())).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("비공개 방에는 방 코드 입장권으로만 들어간다. 빈자리 자동 배정, 같이 하기, 친구 목록의 플레이 중인 게임에는 나오지 않는다")
    void t49() throws Exception {
        Member student = memberService.findByUsername("user2").get();
        Member friend = memberService.findByUsername("user3").get();
        privateRoomGrace(3000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());

        Client a = connect("/ws/play?ticket=" + playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true));
        a.next("init");
        assertThat(roomManager.seatsByRoom(gameId)).containsExactly(1);

        // 그냥 들어오면 비공개 방에 빈자리가 있어도 새 공개 방이 열린다
        Client b = join(gameId, false, friend, "서연");
        assertThat(b.next("init").path("players").size()).isEqualTo(1);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);

        // 비공개 방에 있는 회원은 플레이 중인 게임으로 나오지 않고, 같이 하기로 그 방에 들어갈 수 없다
        assertThat(roomManager.findPlayingGames(List.of(student.getId()))).isEmpty();
        assertThat(roomManager.checkFriendRoom(gameId, room.roomId(), List.of(student.getId()), 12))
                .isEqualTo(RoomManager.FriendRoomCheck.NO_FRIEND);
        String friendTicket = playTicketService.issue(friend.getId(), "서연2", gameId, false, room.roomId());
        assertThat(connect("/ws/play?ticket=" + friendTicket).closed()).isEqualTo(PlaySocketHandler.ROOM_GONE);

        // 자리가 다 차면 FULL
        assertThat(roomManager.checkPrivateRoom(gameId, room.code(), 1).result()).isEqualTo(RoomManager.PrivateRoomCheck.Result.FULL);
    }

    @Test
    @DisplayName("비공개 방은 만든 사람이 나가도, 모두 나가도 바로 닫히지 않고, 아무도 없는 채로 정해진 시간이 지나야 닫힌다")
    void t50() throws Exception {
        Member student = memberService.findByUsername("user2").get();
        privateRoomGrace(1500);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());

        Client teacher = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        teacher.next("init");
        teacher.session.close();
        Thread.sleep(500);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1); // 아직 열려 있다

        // 잠깐 비었다가 같은 코드로 다시 들어오면 같은 방이다
        assertThat(roomManager.checkPrivateRoom(gameId, room.code(), 12).roomId()).isEqualTo(room.roomId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true));
        a.next("init");
        Thread.sleep(1700); // 사람이 있으면 시간이 지나도 닫히지 않는다
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);

        String lateTicket = playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true);
        a.session.close();
        waitUntil(() -> roomManager.roomCount() == 0);
        assertThat(roomManager.checkPrivateRoom(gameId, room.code(), 12).result()).isEqualTo(RoomManager.PrivateRoomCheck.Result.NOT_FOUND);
        // 닫힌 뒤에 온 입장권은 새 방을 열지 않고 이유를 알리며 닫는다
        assertThat(connect("/ws/play?ticket=" + lateTicket).closed()).isEqualTo(PlaySocketHandler.PRIVATE_ROOM_GONE);
        assertThat(roomManager.roomCount()).isZero();
        // 닫히면 같은 회원이 새 방을 만들 수 있다
        assertThat(roomManager.createPrivateRoom(gameId, owner.getId()).code()).isNotEqualTo(room.code());
    }

    @Test
    @DisplayName("아무도 들어오지 않은 비공개 방도 정해진 시간이 지나면 닫히고 저장소를 돌려준다")
    void t51() {
        privateRoomGrace(300);

        roomManager.createPrivateRoom(gameId, owner.getId());

        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);
        waitUntil(() -> roomManager.roomCount() == 0);
        waitUntil(() -> calls("close", gameId) == calls("open", gameId));
    }

    @Test
    @DisplayName("운영자가 게임을 비공개로 바꾸면 비공개 방도 사람이 있든 없든 바로 닫힌다")
    void t52() throws Exception {
        privateRoomGrace(60_000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        a.next("init");
        Member other = memberService.findByUsername("user2").get();
        roomManager.createPrivateRoom(gameId, other.getId()); // 아무도 없는 비공개 방

        gameAppService.hide(gameId);

        assertThat(a.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        // 비어 있던 방도 닫기 예약을 기다리지 않고 닫힌다
        waitUntil(() -> roomManager.roomCount() == 0);
        waitUntil(() -> calls("close", gameId) == calls("open", gameId));
    }

    @Test
    @DisplayName("방 코드 입장권을 받은 뒤 방이 꽉 차면 이유를 알리며 닫고, 방 코드 입장권으로는 공개 방에 들어갈 수 없다")
    void t53() throws Exception {
        Member student = memberService.findByUsername("user2").get();
        Member other = memberService.findByUsername("user3").get();
        privateRoomGrace(3000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        a.next("init");
        String lateTicket = playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true);

        setMaxPlayers(1); // 입장권을 받은 뒤 방이 꽉 찬 것과 같다
        assertThat(connect("/ws/play?ticket=" + lateTicket).closed()).isEqualTo(PlaySocketHandler.ROOM_FULL);

        setMaxPlayers(12);
        Client b = join(gameId, false, other, "서연"); // 공개 방
        b.next("init");
        String publicRoomId = roomManager.findPlayingGames(List.of(other.getId())).get(other.getId()).roomId();
        String wrongKind = playTicketService.issue(student.getId(), "민재", gameId, false, publicRoomId, true);
        assertThat(connect("/ws/play?ticket=" + wrongKind).closed()).isEqualTo(PlaySocketHandler.PRIVATE_ROOM_GONE);
        assertThat(roomManager.seatsByRoom(gameId)).containsExactlyInAnyOrder(1, 1);
    }

    @Test
    @DisplayName("같은 회원이 비공개 방 만들기를 동시에 두 번 눌러도 방은 하나만 열리고, 남는 저장소는 돌려준다")
    void t54() throws Exception {
        privateRoomGrace(3000);
        // 두 요청이 모두 락 밖에서 저장소를 받아 온 뒤에 방을 열게 한다
        CountDownLatch bothPrepared = new CountDownLatch(2);
        doAnswer(open -> {
            bothPrepared.countDown();
            bothPrepared.await(5, TimeUnit.SECONDS);
            return open.callRealMethod();
        }).when(dataStoreService).open(eq(gameId), any());

        CompletableFuture<RoomManager.PrivateRoom> first = CompletableFuture.supplyAsync(() -> roomManager.createPrivateRoom(gameId, owner.getId()));
        CompletableFuture<RoomManager.PrivateRoom> second = CompletableFuture.supplyAsync(() -> roomManager.createPrivateRoom(gameId, owner.getId()));

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(second.get(5, TimeUnit.SECONDS));
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);
        assertThat(calls("open")).isEqualTo(2);
        assertThat(calls("close")).isEqualTo(1); // 늦게 온 요청이 받아 온 저장소
    }

    @Test
    @DisplayName("게임을 다시 발행한 뒤 비공개 방을 만들면, 옛 방이 비어 있으면 새 버전의 방을 연다. 옛 버전 방은 그대로 두었다가 닫힌다")
    void t55() throws Exception {
        privateRoomGrace(1500);
        RoomManager.PrivateRoom oldRoom = roomManager.createPrivateRoom(gameId, owner.getId());

        gameAppService.saveDraft(owner, gameId, "방 테스트", "", List.of(), Place.template("3d"), null);
        gameAppService.publish(owner, gameId);
        RoomManager.PrivateRoom newRoom = roomManager.createPrivateRoom(gameId, owner.getId());

        assertThat(oldRoom.roomId()).startsWith(gameId + ":v1:p");
        assertThat(newRoom.roomId()).startsWith(gameId + ":v2:p");
        assertThat(newRoom.code()).isNotEqualTo(oldRoom.code());
        assertThat(roomManager.createPrivateRoom(gameId, owner.getId())).isEqualTo(newRoom);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);
        waitUntil(() -> roomManager.roomCount() == 0); // 아무도 없으므로 둘 다 닫힌다
    }

    @Test
    @DisplayName("수업 중(사람이 있는 비공개 방)에 게임을 다시 발행해도, 다시 만들면 같은 방과 코드를 준다")
    void t56() throws Exception {
        privateRoomGrace(3000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        a.next("init");

        gameAppService.saveDraft(owner, gameId, "방 테스트", "", List.of(), Place.template("3d"), null);
        gameAppService.publish(owner, gameId);

        assertThat(roomManager.createPrivateRoom(gameId, owner.getId())).isEqualTo(room);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);
    }
}
