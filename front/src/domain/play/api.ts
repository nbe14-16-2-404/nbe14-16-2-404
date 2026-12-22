// 플레이 화면이 쓰는 API 호출.
import { type GameAppDto, call } from "@/domain/studio/api";
import client from "@/global/backend/client";

// GET /api/v1/game-apps/{id} — 공개 상세. 스크립트와 비밀키 이름은 들어 있지 않다.
export function getPublicGame(gameId: number) {
  return call<GameAppDto>(() =>
    client.GET("/api/v1/game-apps/{id}", {
      params: { path: { id: gameId } },
    }),
  );
}

// POST /api/v1/ws-tickets — 웹소켓 입장권(30초, 1회용). 연결할 때마다 새로 받는다.
// 이 API는 아직 없다. 주소와 gameAppId는 API 명세서를 따랐고, 테스트 플레이 여부(draft)와 응답({ ticket })의 이름은 명세에 없어 임시로 정했다.
// 방은 고르지 않는다. 방 ID나 방 코드를 보내지 않으면 서버가 빈자리가 있는 방에 넣어 준다.
// API가 생기면 schema.d.ts를 다시 만들고 fetch 대신 client.POST를 쓴다.
export function issuePlayTicket(gameAppId: number, draft: boolean) {
  return call<{ ticket: string }>(async () => {
    const res = await fetch("/api/v1/ws-tickets", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ gameAppId, draft }),
    });
    const body = await res.json();
    return res.ok ? { data: body } : { error: body };
  });
}

// 웹소켓은 백엔드에 직접 연결한다. Vercel의 rewrites는 웹소켓을 넘겨 주지 않는다.
// 그래서 로그인 쿠키가 실리지 않고, 대신 입장권으로 누구인지 알린다.
export function playSocketUrl(ticket: string) {
  const base = process.env.NEXT_PUBLIC_API_BASE_URL!.replace(/\/+$/, "");
  // http → ws, https → wss
  return `${base.replace(/^http/, "ws")}/ws/play?ticket=${encodeURIComponent(ticket)}`;
}
