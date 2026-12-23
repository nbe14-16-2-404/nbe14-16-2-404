package com.back.domain.play.room;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class PlayTicketServiceTest {
    PlayTicketService service;
    long now;

    @BeforeEach
    void setUp() {
        service = new PlayTicketService();
        now = 1_000_000;
        service.clock = () -> now;
    }

    @Test
    @DisplayName("발급한 입장권을 쓰면 담아 둔 회원·게임·테스트 플레이 여부가 나온다")
    void t1() {
        String token = service.issue(7, "하준", 3L, true);

        PlayTicket ticket = service.consume(token);
        assertThat(ticket.memberId()).isEqualTo(7);
        assertThat(ticket.nickname()).isEqualTo("하준");
        assertThat(ticket.gameAppId()).isEqualTo(3L);
        assertThat(ticket.draft()).isTrue();
        assertThat(ticket.roomId()).isNull();
    }

    @Test
    @DisplayName("한 번 쓴 입장권은 다시 쓸 수 없다")
    void t2() {
        String token = service.issue(7, "하준", 3L, false);

        assertThat(service.consume(token)).isNotNull();
        assertThat(service.consume(token)).isNull();
    }

    @Test
    @DisplayName("30초가 지나면 쓸 수 없다. 30초 안에는 쓸 수 있다")
    void t3() {
        String late = service.issue(7, "하준", 3L, false);
        String onTime = service.issue(7, "하준", 3L, false);

        now += PlayTicketService.TTL_MILLIS - 1;
        assertThat(service.consume(onTime)).isNotNull();
        now += 1;
        assertThat(service.consume(late)).isNull();
    }

    @Test
    @DisplayName("없거나 비어 있는 입장권은 null")
    void t4() {
        assertThat(service.consume(null)).isNull();
        assertThat(service.consume("")).isNull();
        assertThat(service.consume("nope")).isNull();
    }

    @Test
    @DisplayName("쓰지 않고 만료된 입장권은 다음 발급 때 메모리에서 지운다")
    void t5() {
        service.issue(7, "하준", 3L, false);
        service.issue(7, "하준", 3L, false);
        now += PlayTicketService.TTL_MILLIS;

        service.issue(7, "하준", 3L, false);
        assertThat(service.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("입장권은 매번 다르고 주소에 그대로 넣을 수 있는 글자만 쓴다")
    void t6() {
        String a = service.issue(7, "하준", 3L, false);
        String b = service.issue(7, "하준", 3L, false);

        assertThat(a).isNotEqualTo(b);
        assertThat(a).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    @DisplayName("같은 입장권을 여러 스레드가 동시에 써도 한 번만 성공한다")
    void t7() throws Exception {
        String token = service.issue(7, "하준", 3L, false);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<PlayTicket>> uses = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                uses.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                    return service.consume(token);
                }, pool));
            }
            start.countDown();

            long succeeded = 0;
            for (CompletableFuture<PlayTicket> use : uses) if (use.get(5, TimeUnit.SECONDS) != null) succeeded++;
            assertThat(succeeded).isEqualTo(1);
        } finally {
            pool.shutdown();
        }
    }
}
