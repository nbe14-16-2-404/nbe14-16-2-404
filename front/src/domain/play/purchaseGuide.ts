// 구매 창이 무엇을 안내할지 정한다.

/** 서버가 잔액이 모자라다고 답했는지 */
export const isNotEnoughCoin = (resultCode?: string) => resultCode === "400-8";

/**
 * @param balance 지금 잔액. 모르면 null
 * @param failure 마지막 구매가 실패한 이유. 아직 사지 않았으면 null
 * @returns shortage 모자란 코인. 0보다 크면 구매를 막고 충전을 안내한다. error 보여 줄 오류. 없으면 빈 문자열
 */
export function purchaseGuide(
  balance: number | null,
  price: number,
  failure: { msg: string; resultCode?: string } | null,
) {
  const isNotEnough = isNotEnoughCoin(failure?.resultCode);
  // 다른 이유로 실패했으면 잔액이 모자라도 막지 않는다. 응답만 못 받고 이미 사졌을 수 있어서,
  // 같은 키로 다시 눌러 결과를 확인할 수 있어야 한다.
  const canGuideCharge = !failure || isNotEnough;

  return {
    shortage:
      canGuideCharge && balance !== null ? Math.max(price - balance, 0) : 0,
    // 잔액 부족은 잔액을 알면 모자란 코인으로 안내한다. 충전한 뒤에는 옛 오류를 남기지 않는다.
    error: failure && !(isNotEnough && balance !== null) ? failure.msg : "",
  };
}
