// 코인 충전 API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
import { type Result, call } from "@/domain/studio/api";
import type { ChargeParams } from "@/domain/wallet/chargeResult";
import { shareInFlight } from "@/domain/wallet/shareInFlight";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type Schemas = components["schemas"];

export type PaymentDto = Schemas["PaymentDto"];

export type ChargePackage = Schemas["PaymentCreateReqBody"]["chargePackage"];

/**
 * 화면에 보여 줄 충전 상품. 백엔드 ChargePackage와 값이 같아야 한다.
 * 보여 주기만 하는 값이다. 실제 결제 금액은 서버가 주문을 만들 때 정한다.
 */
export const CHARGE_PACKAGES: {
  id: ChargePackage;
  amountKrw: number;
  coins: number;
}[] = [
  { id: "KRW_1000", amountKrw: 1_000, coins: 100 },
  { id: "KRW_5000", amountKrw: 5_000, coins: 500 },
  { id: "KRW_10000", amountKrw: 10_000, coins: 1_000 },
];

export const formatKrw = (amount: number) =>
  `${amount.toLocaleString("ko-KR")}원`;

/** POST /api/v1/payments. 충전 주문을 만든다. 금액이 아니라 상품만 보낸다. */
export function createPayment(chargePackage: ChargePackage) {
  return call<PaymentDto>(() =>
    client.POST("/api/v1/payments", { body: { chargePackage } }),
  );
}

// 같은 주문의 승인 요청을 하나로 합친다. key는 주문 번호다.
const shareConfirm = shareInFlight<Result<PaymentDto>>();

/**
 * POST /api/v1/payments/confirm. 결제를 승인하고 코인을 받는다.
 * 같은 주문의 요청이 진행 중이면 새로 보내지 않고 그 결과를 함께 기다린다.
 * 개발 모드(StrictMode)는 effect를 두 번 실행하는데, 승인이 겹치면 토스가 "처리 중" 오류를 줄 수 있어서다.
 */
export function confirmPayment(params: ChargeParams) {
  return shareConfirm(params.orderId, () =>
    call<PaymentDto>(() =>
      client.POST("/api/v1/payments/confirm", { body: params }),
    ),
  );
}
