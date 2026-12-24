// 상점의 상품을 지금 살 수 있는지 판단한다. 화면과 테스트가 함께 쓰려고 React와 API 호출 없이 따로 둔다.

export type PurchaseState =
  | "OWNED" // 이미 샀다. 같은 상품은 한 번만 살 수 있다.
  | "MINE" // 내 게임의 상품이라 살 수 없다.
  | "UNKNOWN_BALANCE" // 잔액을 아직 모른다. 모르는 채로 사게 하지 않는다.
  | "NOT_ENOUGH" // 잔액이 모자란다.
  | "BUYABLE";

type Target = { price: number; owned: boolean; mine: boolean };

// 보유·내 상품을 잔액보다 먼저 본다. 이미 가진 상품에 "코인이 부족해요"가 뜨면 사야 하는 것처럼 보인다.
export function purchaseStateOf(
  product: Target,
  balance: number | null,
): PurchaseState {
  if (product.owned) return "OWNED";
  if (product.mine) return "MINE";
  if (balance === null) return "UNKNOWN_BALANCE";
  if (balance < product.price) return "NOT_ENOUGH";

  return "BUYABLE";
}

// 구매 요청이 실패했을 때 같은 키로 다시 보내야 하는지.
// 서버가 답한 실패(resultCode 있음)는 처리되지 않은 것이 확실하므로 다음 시도는 새 키를 쓴다.
// 답을 받지 못했으면(연결 끊김) 서버에서 처리됐을 수도 있다. 같은 키로 다시 보내야 두 번 사지 않는다.
export const shouldKeepKey = (resultCode: string | undefined) =>
  resultCode === undefined;

// 보던 쪽이 사라졌을 때 옮겨 갈 쪽. 2쪽을 보는 사이 상품이 줄어 전체가 1쪽이 되면 2쪽은 비어서 온다.
// 그때는 쪽 번호도 그려지지 않아 돌아갈 방법이 없으므로 마지막 쪽(최소 1)으로 옮긴다. 옮길 필요가 없으면 null.
export function pageToMoveTo(page: number, totalPages: number): number | null {
  const lastPage = Math.max(1, totalPages);

  return page > lastPage ? lastPage : null;
}
