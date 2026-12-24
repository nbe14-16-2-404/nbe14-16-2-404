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
