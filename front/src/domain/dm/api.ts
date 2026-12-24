// DM API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
import { call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

export type DmMessagePage = components["schemas"]["DmMessagePageDto"];

type DmMessageDto = components["schemas"]["DmMessageDto"];

// GET /api/v1/dm/{memberId}/messages. 최근 것부터 30개. cursor를 넘기면 그보다 오래된 메시지를 받는다.
export function getMessages(memberId: number, cursor: number | null) {
  return call<DmMessagePage>(() =>
    client.GET("/api/v1/dm/{memberId}/messages", {
      params: {
        path: { memberId },
        // 처음에는 cursor를 보내지 않는다. (null을 보내면 400-1)
        query: cursor === null ? {} : { cursor },
      },
    }),
  );
}

// POST /api/v1/dm/{memberId}/messages. 친구가 아니면 403-7, 내용이 비었거나 500자를 넘으면 400-1.
export function sendMessage(memberId: number, content: string) {
  return call<DmMessageDto>(() =>
    client.POST("/api/v1/dm/{memberId}/messages", {
      params: { path: { memberId } },
      body: { content },
    }),
  );
}

// GET /api/v1/dm/unread. 지금 친구인 상대에게서 받고 아직 읽지 않은 메시지의 개수.
export function getUnread() {
  return call<components["schemas"]["DmUnreadDto"]>(() =>
    client.GET("/api/v1/dm/unread"),
  );
}

// PUT /api/v1/dm/{memberId}/read. 그 상대와의 대화를 messageId까지 읽은 것으로 표시한다.
// 읽은 곳은 앞으로만 가서, 같은 값이나 더 오래된 값을 다시 보내도 된다. 응답의 unreadCount가 남은 개수다.
export function markRead(memberId: number, messageId: number) {
  return call<components["schemas"]["DmReadDto"]>(() =>
    client.PUT("/api/v1/dm/{memberId}/read", {
      params: { path: { memberId } },
      body: { messageId },
    }),
  );
}
