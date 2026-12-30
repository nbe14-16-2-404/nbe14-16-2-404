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
