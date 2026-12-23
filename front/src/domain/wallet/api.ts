// 내 어의코인 잔액·거래 내역 API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 응답 처리(call)는 게임 제작 쪽(domain/studio/api.ts)과 같아서 그대로 가져다 쓴다.
import { call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type Schemas = components["schemas"];

export type WalletDto = Schemas["WalletDto"];

export type LedgerEntryDto = Schemas["LedgerEntryDto"];

export type LedgerEntryType = LedgerEntryDto["type"];

export type LedgerPage = Schemas["PageDtoLedgerEntryDto"];

// GET /api/v1/wallet. 아직 거래가 없으면 잔액 0.
export function getWallet() {
  return call<WalletDto>(() => client.GET("/api/v1/wallet"));
}

// GET /api/v1/wallet/ledger. 최신 순.
export function getLedger(page: number, pageSize: number) {
  return call<LedgerPage>(() =>
    client.GET("/api/v1/wallet/ledger", {
      params: { query: { page, pageSize } },
    }),
  );
}

// 거래 종류를 화면에 보여 줄 이름. FEE(수수료)는 플랫폼 지갑에만 생기지만 빠짐없이 적어 둔다.
export const LEDGER_TYPE_LABELS: Record<LedgerEntryType, string> = {
  GRANT: "운영자 지급",
  CHARGE: "충전",
  PURCHASE: "구매",
  SALE: "판매 수익",
  FEE: "수수료",
  PAYOUT: "정산",
};

export const formatCoin = (amount: number) =>
  `${amount.toLocaleString("ko-KR")}코인`;

// 늘어난 거래는 +, 줄어든 거래는 -를 붙인다.
export const formatSignedCoin = (amount: number) =>
  `${amount > 0 ? "+" : ""}${formatCoin(amount)}`;
