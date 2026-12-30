// 토스 결제창에서 돌아온 주소를 읽고, 승인 실패를 어떻게 다룰지 정하는 규칙.
// 화면과 떼어 두어 React 없이 테스트한다.

/** 승인 요청에 필요한 값. 토스가 성공 페이지 주소에 붙여 준다. */
export type ChargeParams = {
  paymentKey: string;
  orderId: string;
  amount: number;
};

/** 성공 페이지 주소에서 승인에 필요한 값을 꺼낸다. 하나라도 없거나 금액이 숫자가 아니면 null. */
export function readChargeParams(params: {
  get(name: string): string | null;
}): ChargeParams | null {
  const paymentKey = params.get("paymentKey");
  const orderId = params.get("orderId");
  const amount = params.get("amount");

  // Number("")와 Number(null)은 0이 되므로, 바꾸기 전에 숫자로만 된 글자인지 확인한다.
  if (!paymentKey || !orderId || !amount || !/^\d+$/.test(amount)) return null;

  return { paymentKey, orderId, amount: Number(amount) };
}

/**
 * 같은 값으로 승인을 다시 요청해도 되는 실패인지.
 * 응답을 못 받았거나(resultCode 없음) 서버 쪽 문제(5xx)면 돈이 나갔는지 아직 모르므로 다시 확인해야 한다.
 * 4xx는 서버가 확실히 거절한 것이라 다시 보내도 결과가 같다.
 */
export const canRetryConfirm = (resultCode?: string) =>
  resultCode === undefined || resultCode.startsWith("5");

/**
 * 실패 페이지에 보여 줄 제목과 이유. 토스가 주소에 붙여 준 code로 고른다.
 * 함께 오는 message는 누구나 바꿔 넣을 수 있어 쓰지 않고, 우리가 정한 문구만 보여 준다.
 * 코드 목록: https://docs.tosspayments.com/sdk/v2/error-codes (failUrl로 전달되는 에러)
 */
export function chargeFailNotice(code: string | null): {
  title: string;
  reason: string;
} {
  switch (code) {
    case "PAY_PROCESS_CANCELED":
      return {
        title: "결제를 취소했어요",
        reason: "결제를 끝내기 전에 취소했어요.",
      };
    case "REJECT_CARD_COMPANY":
      return {
        title: "결제하지 못했어요",
        reason:
          "카드사에서 결제를 거절했어요. 카드 정보를 확인하거나 다른 카드를 써 주세요.",
      };
    case "PAY_PROCESS_ABORTED":
      return {
        title: "결제하지 못했어요",
        reason: "결제가 중간에 멈췄어요. 잠시 후 다시 시도해 주세요.",
      };
    default:
      return {
        title: "결제하지 못했어요",
        reason: "결제 중에 문제가 생겼어요. 잠시 후 다시 시도해 주세요.",
      };
  }
}
