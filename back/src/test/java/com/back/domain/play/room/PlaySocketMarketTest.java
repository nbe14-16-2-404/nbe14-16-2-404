package com.back.domain.play.room;

import com.back.domain.play.game.place.Place;
import com.back.domain.shop.product.entity.Product;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

/** 게임 안 상품과 구매 */
class PlaySocketMarketTest extends PlaySocketTestBase {
    @Test
    @DisplayName("스크립트의 market은 그 게임에 등록된 상품만 안다")
    void t30() throws Exception {
        Place place = Place.template("3d");
        place.script = """
                players.onJoin((p) => {
                  p.message([market.hasProduct('CHECKPOINT'), market.hasProduct('OTHER')].join());
                  try { market.prompt(p, 'OTHER'); } catch (e) { p.message(e.message); }
                });
                """;
        long id = gameAppService.create(owner, "상품 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        productService.registerGameProduct(owner, id, "CHECKPOINT", "체크포인트 이용권", 50);
        productService.registerGameProduct(owner, gameId, "OTHER", "다른 게임의 상품", 50);

        Client a = join(id, "하준");
        assertThat(a.next("msg").path("text").asString()).isEqualTo("true,false");
        assertThat(a.next("msg").path("text").asString()).isEqualTo("이 게임에 등록되지 않은 상품입니다: OTHER");
    }

    @Test
    @DisplayName("구매 창은 요청한 플레이어 화면에만 하나씩 뜨고, 사면 그 회원의 모든 접속에 알리며, 다시 들어와도 가지고 있다")
    void purchase() throws Exception {
        Product product = createProductRoom("""
                players.onJoin((p) => p.message('보유 ' + p.owns('CHECKPOINT')));
                players.onChat((p) => p.message(market.prompt(p, 'CHECKPOINT').reason || '창 띄움'));
                players.onPurchase((p, code) => p.message('구매 ' + code + ' ' + p.owns(code)));
                """);
        long id = product.getGameAppId();
        Client a = join(id, false, buyer, "하준");
        Client b = join(id, false, buyer, "하준 탭2");
        Client other = join(id, "민재");
        for (Client client : List.of(a, b, other)) assertThat(client.nextText()).isEqualTo("보유 false");

        a.chat("살래");
        JsonNode offer = a.next("purchase");
        assertThat(offer.path("buyerId").asLong()).isEqualTo(buyer.getId());
        assertThat(offer.path("productId").asLong()).isEqualTo(product.getId());
        assertThat(offer.path("name").asString()).isEqualTo("체크포인트 이용권");
        assertThat(offer.path("price").asLong()).isEqualTo(50);
        assertThat(a.nextText()).isEqualTo("창 띄움");
        assertThat(b.messages).noneMatch(m -> m.path("t").asString().equals("purchase"));

        a.chat("또");
        assertThat(a.nextText()).isEqualTo("구매 창이 이미 열려 있습니다");
        a.send(Map.of("t", "purchaseClosed"));
        a.chat("바로 또");
        assertThat(a.nextText()).isEqualTo("잠시 뒤에 다시 시도해 주세요");
        Thread.sleep(Room.PURCHASE_GAP_MS);
        a.chat("다시");
        a.next("purchase");
        assertThat(a.nextText()).isEqualTo("창 띄움");

        purchaseService.purchase(buyer, product.getId(), "key");
        purchaseService.purchase(buyer, product.getId(), "key"); // 재전송은 다시 알리지 않는다
        assertThat(a.nextText()).isEqualTo("구매 CHECKPOINT true");
        assertThat(b.nextText()).isEqualTo("구매 CHECKPOINT true");
        a.chat("산 뒤");
        assertThat(a.nextText()).isEqualTo("이미 가진 상품입니다");
        assertThat(other.messages).noneMatch(m -> m.path("text").asString().startsWith("구매"));

        assertThat(join(id, false, buyer, "하준").nextText()).isEqualTo("보유 true");
    }

    @Test
    @DisplayName("가진 상품을 읽은 뒤 방에 들어가기 전에 끝난 구매도 들어가자마자 알린다")
    void purchaseWhileJoining() throws Exception {
        Product product = createProductRoom("""
                players.onJoin((p) => p.message('보유 ' + p.owns('CHECKPOINT')));
                players.onPurchase((p, code) => p.message('구매 ' + code));
                """);
        doAnswer(invocation -> {
            Object owned = invocation.callRealMethod();
            // 조회의 읽기 전용 트랜잭션에 끼지 않고 따로 커밋되게 다른 스레드에서 산다
            if (((Set<?>) owned).isEmpty())
                CompletableFuture.runAsync(() -> purchaseService.purchase(buyer, product.getId(), "key")).join();
            return owned;
        }).when(purchaseService).findOwnedProductCodes(buyer.getId(), product.getGameAppId());

        Client client = join(product.getGameAppId(), false, buyer, "하준");

        assertThat(client.nextText()).isEqualTo("보유 false");
        assertThat(client.nextText()).isEqualTo("구매 CHECKPOINT");
    }

    @Test
    @DisplayName("비공개 방에서도 상품이 보이고, 사면 알린다")
    void purchaseInPrivateRoom() throws Exception {
        Product product = createProductRoom("""
                players.onJoin((p) => p.message('상품 ' + market.hasProduct('CHECKPOINT')));
                players.onPurchase((p, code) => p.message('구매 ' + code));
                """);
        long id = product.getGameAppId();
        privateRoomGrace(300);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(id, owner.getId());
        Client client = connect("/ws/play?ticket=" + playTicketService.issue(buyer.getId(), "하준", id, false, room.roomId(), true));
        assertThat(client.nextText()).isEqualTo("상품 true");

        purchaseService.purchase(buyer, product.getId(), "key");
        assertThat(client.nextText()).isEqualTo("구매 CHECKPOINT");
    }

    /** 50코인 이용권을 파는 게임을 발행하고, 100코인을 가진 구매자(buyer)를 만든다 */
    Product createProductRoom(String script) {
        Place place = Place.template("3d");
        place.script = script;
        long id = gameAppService.create(owner, "상품 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        buyer = memberService.join("buyer" + System.nanoTime(), "1234", "구매자");
        walletService.grant(memberService.findByUsername("admin").get(), buyer, 100, "지급");
        return productService.registerGameProduct(owner, id, "CHECKPOINT", "체크포인트 이용권", 50);
    }

    @Test
    @DisplayName("방이 열린 뒤에 등록한 상품은 그 방에서는 보이지 않고, 다시 발행하면 다음 입장부터 보인다")
    void productRegisteredAfterRoomOpened() throws Exception {
        Place place = Place.template("3d");
        place.script = "players.onJoin((p) => p.message(String(market.hasProduct('CHECKPOINT'))));";
        long id = gameAppService.create(owner, "상품 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        assertThat(join(id, "하준").next("msg").path("text").asString()).isEqualTo("false");
        productService.registerGameProduct(owner, id, "CHECKPOINT", "체크포인트 이용권", 50);
        assertThat(join(id, "민재").next("msg").path("text").asString()).isEqualTo("false"); // 하준이 있는 방에 들어간다

        gameAppService.publish(owner, id);
        assertThat(join(id, "서연").next("msg").path("text").asString()).isEqualTo("true");
    }
}
