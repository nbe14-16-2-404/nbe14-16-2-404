"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import { gameAppUrl } from "@/domain/gameApp/api";
import { type InventoryItemDto, getInventory } from "@/domain/inventory/api";
import { formatCoin } from "@/domain/wallet/api";
import withLogin from "@/global/auth/hoc/withLogin";

// 산 시각에는 시간대가 붙어 온다. 보는 사람의 시간대로 바꿔 날짜만 보여 준다.
const formatDate = (dateTime: string) =>
  new Date(dateTime).toLocaleDateString("ko-KR");

// 상품이 어디 것인지. 게임 상품은 게임 제목, 플랫폼 상품은 "플랫폼 상품"으로 보여 준다.
function ItemSource({ item }: { item: InventoryItemDto }) {
  if (item.platform) return <span>플랫폼 상품</span>;

  // 게임이 지워졌거나 해서 제목을 알 수 없는 경우
  if (item.gameAppId === null || item.gameTitle === null)
    return <span>게임을 찾을 수 없어요</span>;

  // 운영자가 내린 게임은 상세 화면이 열리지 않으므로 링크를 걸지 않는다.
  if (!item.gamePublished) return <span>{item.gameTitle} (지금은 비공개)</span>;

  return (
    <Link href={gameAppUrl(item.gameAppId)} className="underline">
      {item.gameTitle}
    </Link>
  );
}

// 인벤토리 화면. 내가 산 상품을 보여 준다. 읽기만 한다.
export default withLogin(function Page() {
  const [items, setItems] = useState<InventoryItemDto[] | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // "다시 시도"를 누르면 늘어나서 다시 불러온다.
  const [reloadCount, setReloadCount] = useState(0);

  useEffect(() => {
    let ignore = false;

    getInventory().then((res) => {
      if (ignore) return;

      // 실패해도 앞서 받은 목록은 그대로 둔다.
      if (res.ok) setItems(res.data);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [reloadCount]);

  return (
    <div className="flex flex-col gap-4 p-4">
      <div className="flex items-baseline justify-between">
        <h1 className="text-xl font-bold">인벤토리</h1>
        {items && (
          <span className="text-sm text-gray-500">{items.length}개</span>
        )}
      </div>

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

      {!items && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {items && items.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          아직 산 상품이 없어요.
        </p>
      )}

      {items && items.length > 0 && (
        <ul className="divide-y rounded border">
          {items.map((item) => (
            <li
              key={item.purchaseId}
              className="flex items-center justify-between gap-3 p-3"
            >
              <div className="flex min-w-0 flex-col gap-0.5">
                <span className="font-bold break-words">{item.name}</span>
                <span className="text-sm break-words text-gray-500">
                  <ItemSource item={item} />
                </span>
              </div>
              <div className="flex shrink-0 flex-col items-end gap-0.5">
                <span className="text-sm">{formatCoin(item.price)}</span>
                <span className="text-xs text-gray-500">
                  {formatDate(item.purchasedAt)}
                </span>
              </div>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
});
