// 게임 제작(회원이 만든 게임) API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 에디터(public/studio/editor.html)는 React 밖의 정적 파일이라 public/studio/api.js를 따로 쓴다.
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

import { toLocationParams } from "../../../public/studio/error-location.js";

type Schemas = components["schemas"];

// 생성된 타입은 모든 필드를 필수로 만들어서, 발행 전이거나 공개를 내렸으면 publishedAt이 null이라는 것을 모른다. 그래서 여기서 고친다.
export type GameAppDto = Omit<Schemas["GameAppDto"], "publishedAt"> & {
  publishedAt: string | null;
};

export type GameAppPage = {
  content: GameAppDto[];
  pageable: Schemas["PageableDto"];
};

/** 내 게임 목록의 게임. 플레이 횟수와 플레이한 회원 수(주인 제외)는 주인에게만 온다. */
export type MyGameAppDto = GameAppDto & { plays: number; players: number };

export type MyGameAppPage = Omit<GameAppPage, "content"> & {
  content: MyGameAppDto[];
};

export type GameTemplateDto = Schemas["GameTemplateDto"];

/** 새 게임의 시작 맵. 빈 맵이거나 템플릿이다. */
export type StartFrom = { dimension: "2d" | "3d" } | { template: string };

// 실패했을 때 resultCode는 서버가 답한 경우에만 있다(예: "404-1"). 연결 자체가 안 되면 없다.
export type Result<T> =
  { ok: true; data: T } | { ok: false; msg: string; resultCode?: string };

export async function call<T>(
  request: () => Promise<{
    data?: { data: unknown };
    error?: { msg: string; resultCode?: string };
  }>,
): Promise<Result<T>> {
  try {
    const res = await request();
    if (res.error || !res.data)
      return {
        ok: false,
        msg: res.error?.msg ?? "요청을 처리하지 못했어요.",
        resultCode: res.error?.resultCode,
      };

    return { ok: true, data: res.data.data as T };
  } catch {
    return { ok: false, msg: "서버에 연결할 수 없어요." };
  }
}

// GET /api/v1/game-apps/mine
export function getMyGames(page: number, pageSize: number) {
  return call<MyGameAppPage>(() =>
    client.GET("/api/v1/game-apps/mine", {
      params: { query: { page, pageSize } },
    }),
  );
}

// GET /api/v1/game-apps/templates
export function getGameTemplates() {
  return call<GameTemplateDto[]>(() =>
    client.GET("/api/v1/game-apps/templates"),
  );
}

// POST /api/v1/game-apps
export function createGame(title: string, startFrom: StartFrom) {
  return call<GameAppDto>(() =>
    client.POST("/api/v1/game-apps", {
      body: { title, ...startFrom },
    }),
  );
}

// POST /api/v1/game-apps/{id}/duplicate. 상품·비밀키·저장값은 복사되지 않는다. 비공개 처리된 게임은 403-4.
export function duplicateGame(id: number) {
  return call<GameAppDto>(() =>
    client.POST("/api/v1/game-apps/{id}/duplicate", {
      params: { path: { id } },
    }),
  );
}

// POST /api/v1/game-apps/{id}/unpublish. 열린 방도 바로 닫힌다. 운영자가 비공개로 바꾼 게임은 403-4.
export function unpublishGame(id: number) {
  return call<GameAppDto>(() =>
    client.POST("/api/v1/game-apps/{id}/unpublish", {
      params: { path: { id } },
    }),
  );
}

// POST /api/v1/game-apps/{id}/republish. 마지막 공개 버전이 그대로 돌아온다. 운영자가 비공개로 바꾼 게임은 403-4.
export function republishGame(id: number) {
  return call<GameAppDto>(() =>
    client.POST("/api/v1/game-apps/{id}/republish", {
      params: { path: { id } },
    }),
  );
}

// DELETE /api/v1/game-apps/{id}. 발행 전 게임만. 발행했거나 비공개 처리됐거나 상품이 있거나 테스트 플레이 중이면 409-8.
export function deleteGame(id: number) {
  return call<null>(() =>
    client.DELETE("/api/v1/game-apps/{id}", { params: { path: { id } } }),
  );
}

// 에디터는 Next.js 화면이 아니라 정적 파일이다. <Link>·router가 아니라 일반 이동(<a>, location)으로 연다.
// at을 주면 그 파일의 그 줄을 연다. 에디터가 error-location.js의 readLocationParams로 읽는다.
export const editorUrl = (
  gameId: number,
  at?: { name: string; line: number | null },
) => {
  const params = new URLSearchParams({
    game: String(gameId),
    ...(at && toLocationParams(at)),
  });
  return `/studio/editor.html?${params}`;
};
