// 대전 턴 API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수를 쓴다.
// 응답의 RsData를 벗겨, 성공이면 data를, 실패면 resultCode·msg를 돌려준다.
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type Schemas = components["schemas"];

export type GameDto = Schemas["GameDto"];
export type GameTurnDto = Schemas["GameTurnDto"];

// 단어 제출 성공 응답.
// 생성된 타입(schema.d.ts)은 모든 필드를 필수로 만들어서(--properties-required-by-default)
// 봇이 단어를 잇지 못하면 botTurn이 null로 온다는 것을 모른다. 그래서 여기서 직접 적는다.
export type SubmitWordData = {
  userTurn: GameTurnDto;
  botTurn: GameTurnDto | null; // 봇이 단어를 잇지 못하면 null. 이때 game은 이미 끝난(FINISHED) 상태다.
  game: GameDto;
};

export type SubmitWordResult =
  | { ok: true; data: SubmitWordData }
  | { ok: false; resultCode: string; msg: string };

// 서버에 닿지 못했을 때 쓰는 코드. 서버가 주는 코드와 겹치지 않게 단어장 API(domain/vocabulary/api.ts)와 같은 값을 쓴다.
export const NETWORK_ERROR_CODE = "503-0";

/**
 * 단어를 제출한다. POST /api/v1/games/{gameId}/turns
 * 서버가 규칙 검증 → 내 턴 저장 → 봇 응답까지 한 번에 처리하고, 내 턴·봇 턴·대전 상태를 함께 돌려준다.
 */
export async function submitWord(
  gameId: number,
  name: string,
): Promise<SubmitWordResult> {
  try {
    const res = await client.POST("/api/v1/games/{gameId}/turns", {
      params: { path: { gameId } },
      body: { name },
    });

    if (res.error || !res.data) {
      return {
        ok: false,
        resultCode: res.error?.resultCode ?? "500-0",
        msg: res.error?.msg ?? "요청을 처리하지 못했어요.",
      };
    }

    return { ok: true, data: res.data.data as SubmitWordData };
  } catch {
    // 서버가 꺼져 있거나 네트워크가 끊긴 경우. fetch 자체가 실패해 응답이 없다.
    return {
      ok: false,
      resultCode: NETWORK_ERROR_CODE,
      msg: "서버에 연결할 수 없어요.",
    };
  }
}
