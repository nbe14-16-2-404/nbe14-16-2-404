// 인벤토리(내가 산 상품) API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
import { call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

// 생성된 타입(schema.d.ts)은 모든 필드를 필수로 만들어서 null로 올 수 있는 필드를 모른다.
// 플랫폼 상품에는 게임이 없어서 gameAppId와 gameTitle이 null이다.
export type InventoryItemDto = Omit<
  components["schemas"]["InventoryItemDto"],
  "gameAppId" | "gameTitle"
> & {
  gameAppId: number | null;
  gameTitle: string | null;
};

// GET /api/v1/inventory. 최근에 산 순. 쪽을 나누지 않는다.
export function getInventory() {
  return call<InventoryItemDto[]>(() => client.GET("/api/v1/inventory"));
}
