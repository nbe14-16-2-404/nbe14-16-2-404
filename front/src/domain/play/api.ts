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
// 이 API는 아직 없다. 주소는 기획서를 따랐고, 요청({ gameId, draft })과 응답({ ticket }) 모양은 여기서 임시로 정했다.
// API가 생기면 schema.d.ts를 다시 만들고 fetch 대신 client.POST를 쓴다.
export function issuePlayTicket(gameId: number, draft: boolean) {
  return call<{ ticket: string }>(async () => {
    const res = await fetch("/api/v1/ws-tickets", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ gameId, draft }),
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
