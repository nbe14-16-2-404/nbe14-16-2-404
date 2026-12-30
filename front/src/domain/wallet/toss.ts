// 토스 결제창 띄우기. 토스 SDK는 이 파일에서만 쓴다.
import { ANONYMOUS, loadTossPayments } from "@tosspayments/tosspayments-sdk";

import type { PaymentDto } from "@/domain/wallet/paymentApi";

// 클라이언트 키는 브라우저에 공개되는 값이라 NEXT_PUBLIC_으로 둔다. 시크릿 키는 절대 여기에 넣지 않는다.
const clientKey = process.env.NEXT_PUBLIC_TOSS_CLIENT_KEY;

/** 결제창을 띄울 수 있는지. 키가 없으면 주문을 만들기 전에 막는 데 쓴다. */
export const isTossReady = Boolean(clientKey);

/**
 * 카드 결제창을 띄운다. 인증이 끝나면 토스가 성공·실패 페이지로 이동시킨다.
 * 이때는 아직 돈이 나가지 않았다. 성공 페이지에서 승인을 요청해야 결제가 끝난다.
 *
 * @throws 결제창을 띄우지 못했거나, 이동 없이 창이 닫혔을 때
 */
export async function openTossPayment(order: PaymentDto) {
  if (!clientKey) throw new Error("토스 클라이언트 키가 없습니다.");

  const toss = await loadTossPayments(clientKey);

  // 카드를 저장해 두는 기능을 쓰지 않으므로 비회원 키로 충분하다. 회원 번호처럼 짐작할 수 있는 값은 넣으면 안 된다.
  await toss.payment({ customerKey: ANONYMOUS }).requestPayment({
    method: "CARD",
    // 금액은 화면의 상품 목록이 아니라 서버가 만든 주문의 값을 쓴다. 다르면 승인이 거절된다(400-10).
    amount: { currency: "KRW", value: order.amountKrw },
    orderId: order.orderId,
    // 쉼표를 넣지 않는다. "1,000개"로 보냈을 때만 카드 앱에 상품명 대신 가맹점명이 나왔다.
    orderName: `어의코인 ${order.coins}개`,
    successUrl: `${window.location.origin}/wallet/charge/success`,
    failUrl: `${window.location.origin}/wallet/charge/fail`,
  });
}

/** 회원이 결제창을 스스로 닫아서 난 오류인지. 고장이 아니므로 오류로 보여 주지 않는다. */
export const isUserCancel = (error: unknown) =>
  typeof error === "object" &&
  error !== null &&
  "code" in error &&
  (error.code === "USER_CANCEL" || error.code === "PAY_PROCESS_CANCELED");
