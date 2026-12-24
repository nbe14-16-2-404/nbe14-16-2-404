"use client";

import Link from "next/link";

import { useEffect, useRef, useState } from "react";

import { gameAppUrl } from "@/domain/gameApp/api";
import {
  type ShopProductDto,
  type ShopProductPage,
  getProducts,
  purchase,
} from "@/domain/shop/api";
import {
  pageToMoveTo,
  purchaseStateOf,
  shouldKeepKey,
} from "@/domain/shop/purchasable";
import Pagination from "@/domain/vocabulary/components/Pagination";
import { formatCoin, getWallet } from "@/domain/wallet/api";
import withLogin from "@/global/auth/hoc/withLogin";

const PAGE_SIZE = 20;

// 상품이 어디 것인지. 게임 상품은 게임 제목(상세로 가는 링크), 플랫폼 상품은 "플랫폼 상품"으로 보여 준다.
function ProductSource({ product }: { product: ShopProductDto }) {
  if (product.platform || product.gameAppId === null)
    return <span>플랫폼 상품</span>;

  return (
    <Link href={gameAppUrl(product.gameAppId)} className="underline">
      {product.gameTitle}
    </Link>
  );
}

// 상점 화면. 플랫폼 상품과 공개된 게임의 상품을 보고 코인으로 산다.
export default withLogin(function Page() {
  const [balance, setBalance] = useState<number | null>(null);
  const [products, setProducts] = useState<ShopProductPage | null>(null);
  const [page, setPage] = useState(1);
  const [errorMsg, setErrorMsg] = useState("");
  // 구매 결과 안내. 목록을 다시 불러와도 남아 있어야 해서 불러오기 오류(errorMsg)와 따로 둔다.
  const [notice, setNotice] = useState<{ ok: boolean; msg: string } | null>(
    null,
  );
  // 지금 구매 요청을 보내고 있는 상품. 그동안 모든 구매 버튼을 막아 잔액보다 많이 사는 요청이 겹치지 않게 한다.
  const [buyingId, setBuyingId] = useState<number | null>(null);
  // "다시 시도"나 쪽 번호를 누르거나 구매가 끝날 때마다 올려서 다시 불러온다.
  const [reloadCount, setReloadCount] = useState(0);
  // 상품별 구매 키. 답을 받지 못한 요청을 다시 보낼 때 같은 키를 써야 두 번 사지 않는다.
  const keys = useRef(new Map<number, string>());

  useEffect(() => {
    let ignore = false;

    // 잔액과 목록을 함께 받아야 "살 수 있는지"를 맞게 보여 줄 수 있다.
    Promise.all([getWallet(), getProducts(page, PAGE_SIZE)]).then(
      ([walletRes, productsRes]) => {
        if (ignore) return;

        // 둘 다 성공했을 때만 바꾼다. 실패하면 앞서 받은 것을 그대로 둔다.
        if (!walletRes.ok) {
          setErrorMsg(walletRes.msg);
          return;
        }

        if (!productsRes.ok) {
          setErrorMsg(productsRes.msg);
          return;
        }

        // 보던 쪽이 사라졌으면(그사이 상품이 줄어듦) 빈 목록을 보여 주지 않고 마지막 쪽을 다시 불러온다.
        const movedPage = pageToMoveTo(
          page,
          productsRes.data.pageable.totalPages,
        );
        if (movedPage !== null) {
          setPage(movedPage);
          return;
        }

        setBalance(walletRes.data.balance);
        setProducts(productsRes.data);
        setErrorMsg("");
      },
    );

    return () => {
      ignore = true;
    };
  }, [page, reloadCount]);

  const buy = async (product: ShopProductDto) => {
    if (buyingId !== null) return;
    if (
      !confirm(`${product.name}을(를) ${formatCoin(product.price)}에 살까요?`)
    )
      return;

    const key = keys.current.get(product.id) ?? crypto.randomUUID();
    keys.current.set(product.id, key);

    setBuyingId(product.id);
    setNotice(null);

    const res = await purchase(product.id, key);

    setBuyingId(null);

    if (res.ok) {
      keys.current.delete(product.id);
      setNotice({ ok: true, msg: `${product.name}을(를) 샀어요.` });
    } else {
      if (!shouldKeepKey(res.resultCode)) keys.current.delete(product.id);
      setNotice({ ok: false, msg: res.msg });
    }

    // 성공하면 잔액과 "보유 중" 표시를, 실패하면 그사이 바뀐 상태(이미 샀음, 잔액 부족 등)를 서버 값으로 맞춘다.
    setReloadCount((count) => count + 1);
  };

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">상점</h1>

      <div className="flex items-center justify-between gap-3 rounded-lg border border-gray-300 p-4">
        <div className="flex flex-col gap-1">
          <span className="text-sm text-gray-500">내 잔액</span>
          <span className="text-2xl font-bold">
            {balance === null ? "-" : formatCoin(balance)}
          </span>
        </div>
        <Link href="/inventory" className="shrink-0 text-sm underline">
          내가 산 상품 보기
        </Link>
      </div>

      {notice && (
        <p
          role="status"
          className={notice.ok ? "text-blue-700" : "text-red-600"}
        >
          {notice.msg}
        </p>
      )}

      {errorMsg && (
        <div className="flex items-center gap-2">
          <p className="text-red-600">{errorMsg}</p>
          <button
            type="button"
            onClick={() => setReloadCount((count) => count + 1)}
            className="shrink-0 rounded border px-2 py-1 text-sm hover:bg-gray-100"
          >
            다시 시도
          </button>
        </div>
      )}

      {!products && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {products && products.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          아직 살 수 있는 상품이 없어요.
        </p>
      )}

      {products && products.content.length > 0 && (
        <ul className="divide-y rounded border">
          {products.content.map((product) => {
            const state = purchaseStateOf(product, balance);

            return (
              <li
                key={product.id}
                className="flex items-center justify-between gap-3 p-3"
              >
                <div className="flex min-w-0 flex-col gap-0.5">
                  <span className="font-bold">{product.name}</span>
                  <span className="text-sm text-gray-500">
                    <ProductSource product={product} />
                  </span>
                </div>
                <div className="flex shrink-0 flex-col items-end gap-1">
                  <span className="font-bold">{formatCoin(product.price)}</span>
                  {state === "OWNED" && (
                    <span className="text-sm text-gray-500">보유 중</span>
                  )}
                  {state === "MINE" && (
                    <span className="text-sm text-gray-500">내 상품</span>
                  )}
                  {state !== "OWNED" && state !== "MINE" && (
                    <button
                      type="button"
                      onClick={() => buy(product)}
                      disabled={state !== "BUYABLE" || buyingId !== null}
                      className="rounded border px-3 py-1 text-sm hover:bg-gray-100 disabled:cursor-not-allowed disabled:text-gray-400 disabled:hover:bg-transparent"
                    >
                      {buyingId === product.id ? "사는 중" : "구매"}
                    </button>
                  )}
                  {state === "NOT_ENOUGH" && balance !== null && (
                    <span className="text-xs text-red-600">
                      {formatCoin(product.price - balance)}이 부족해요
                    </span>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {products && (
        <Pagination
          // 강조는 실제로 받은 쪽에 맞춘다. 불러오기에 실패하면 목록이 이전 쪽 그대로라서다.
          page={products.pageable.pageNumber}
          totalPages={products.pageable.totalPages}
          onChange={(nextPage) => {
            setPage(nextPage);
            setReloadCount((count) => count + 1);
          }}
        />
      )}
    </div>
  );
});
