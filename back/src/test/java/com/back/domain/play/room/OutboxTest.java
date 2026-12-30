package com.back.domain.play.room;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class OutboxTest {
    final WebSocketSession session = mock(WebSocketSession.class);
    final Outbox outbox = new Outbox(session);
    final List<String> sent = Collections.synchronizedList(new ArrayList<>());
    final CountDownLatch blocked = new CountDownLatch(1);

    @Test
    @DisplayName("넣은 순서대로 보낸다")
    void order() throws Exception {
        doAnswer(i -> sent.add(i.<TextMessage>getArgument(0).getPayload())).when(session).sendMessage(any());

        List<String> expected = IntStream.range(0, 2000).mapToObj(String::valueOf).toList();
        for (String s : expected) outbox.send(new TextMessage(s));

        PlaySocketTestBase.waitUntil(() -> sent.size() == expected.size());
        assertThat(sent).isEqualTo(expected);
    }

    @Test
    @DisplayName("받는 쪽이 멈춰도 기다리지 않고, 한도를 넘게 밀리면 한 번만 끊고 더 보내지 않는다")
    void disconnectsSlowReceiver() throws Exception {
        blockSending();
        TextMessage quarter = new TextMessage("a".repeat(Outbox.MAX_PENDING_BYTES / 4));

        long start = System.nanoTime();
        for (int i = 0; i < 5; i++) outbox.send(quarter); // 보내는 중인 하나를 빼고 한도까지는 쌓는다
        verify(session, after(200).never()).close(any());
        for (int i = 0; i < 3; i++) outbox.send(quarter);
        assertThat(System.nanoTime() - start).isLessThan(2_000_000_000L);

        verify(session, timeout(1000)).close(CloseStatus.SESSION_NOT_RELIABLE);
        blocked.countDown();
        verify(session, after(200).times(1)).sendMessage(any()); // 처음에 막혀 있던 하나뿐
    }

    @Test
    @DisplayName("한도보다 큰 메시지도 밀린 것이 없으면 보낸다")
    void sendsSingleLargeMessage() throws Exception {
        outbox.send(new TextMessage("a".repeat(Outbox.MAX_PENDING_BYTES + 1)));

        verify(session, timeout(1000)).sendMessage(any());
        verify(session, never()).close(any());
    }

    @Test
    @DisplayName("한도보다 큰 메시지를 보내는 중에 다음 메시지가 와도 끊지 않고, 그 뒤로 한도를 넘게 밀리면 끊는다")
    void keepsQueueingBehindLargeMessage() throws Exception {
        blockSending();
        outbox.send(new TextMessage("a".repeat(Outbox.MAX_PENDING_BYTES + 1)));
        TextMessage half = new TextMessage("a".repeat(Outbox.MAX_PENDING_BYTES / 2));
        outbox.send(half);
        outbox.send(half);
        verify(session, after(200).never()).close(any());

        outbox.send(half);
        verify(session, timeout(1000)).close(CloseStatus.SESSION_NOT_RELIABLE);
        blocked.countDown();
    }

    @Test
    @DisplayName("한도보다 큰 메시지가 차례를 기다릴 때 다음 메시지가 와도 끊지 않는다")
    void keepsQueueingAfterWaitingLargeMessage() throws Exception {
        blockSending();
        outbox.send(new TextMessage("a"));
        outbox.send(new TextMessage("a".repeat(Outbox.MAX_PENDING_BYTES + 1)));
        outbox.send(new TextMessage("a"));

        verify(session, after(200).never()).close(any());
        blocked.countDown();
        verify(session, timeout(1000).times(3)).sendMessage(any());
    }

    @Test
    @DisplayName("한도보다 큰 메시지는 하나만 기다릴 수 있다. 앞의 것을 보내기 시작하면 또 넣을 수 있다")
    void allowsOnlyOneWaitingLargeMessage() throws Exception {
        Semaphore sendable = new Semaphore(0);
        doAnswer(i -> {
            sendable.acquire();
            return null;
        }).when(session).sendMessage(any());
        TextMessage large = new TextMessage("a".repeat(Outbox.MAX_PENDING_BYTES + 1));
        outbox.send(new TextMessage("a"));
        outbox.send(large);

        sendable.release();
        verify(session, timeout(1000).times(2)).sendMessage(any()); // 큰 메시지를 보내기 시작했다
        outbox.send(large);
        verify(session, after(200).never()).close(any());

        outbox.send(large);
        verify(session, timeout(1000)).close(CloseStatus.SESSION_NOT_RELIABLE);
        sendable.release(10);
    }

    @Test
    @DisplayName("보내다 실패하면 남은 메시지를 버리고 연결을 끊는다")
    void stopsAfterFailure() throws Exception {
        doThrow(new IOException("끊김")).when(session).sendMessage(any());
        for (int i = 0; i < 10; i++) outbox.send(new TextMessage("a"));

        verify(session, after(200).times(1)).sendMessage(any());
        verify(session).close(CloseStatus.SESSION_NOT_RELIABLE);
    }

    void blockSending() throws Exception {
        doAnswer(i -> {
            blocked.await();
            return null;
        }).when(session).sendMessage(any());
    }
}
