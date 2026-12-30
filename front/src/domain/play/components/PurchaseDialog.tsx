import Link from "next/link";

import { useCallback, useEffect, useRef, useState } from "react";

import { formatCoin } from "@/domain/wallet/api";

import { getBuyerBalance, purchaseProduct } from "../api";
import type { PurchaseOffer } from "../messages";
import { isNotEnoughCoin, purchaseGuide } from "../purchaseGuide";

// 창이 뜨는 순간 게임을 하려고 누른 클릭으로 사지 않게, 그동안 구매 버튼을 막는다.
const BUY_DELAY_MS = 1000;

// 게임 안 상품의 구매 확인 창. 스크립트는 이 창을 띄워 달라고만 할 수 있고, 사는 것은 여기서 구매를 눌러야만 된다.
export function PurchaseDialog({
  offer,
  onBought,
  onClose,
}: {
  offer: PurchaseOffer;
  onBought: () => void;
  onClose: () => void;
}) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  // 창 하나에 키 하나. 응답을 못 받아 다시 눌러도 서버가 한 번만 처리한다.
  const [idempotencyKey] = useState(() => crypto.randomUUID());
  // 모르면 null. 이때는 구매를 막지 않고, 살 수 있는지는 서버가 정한다.
  const [balance, setBalance] = useState<number | null>(null);
  const [canBuy, setCanBuy] = useState(false);
  const [isBuying, setIsBuying] = useState(false);
  const [failure, setFailure] = useState<{
    msg: string;
    resultCode?: string;
  } | null>(null);
  const { shortage, error } = purchaseGuide(balance, offer.price, failure);

  // 요청이 겹치면 마지막 것만 쓴다. 충전 전에 보낸 느린 응답이 충전한 잔액을 덮어쓰지 않게 한다.
  const lastBalanceRequest = useRef(0);
  const loadBalance = useCallback(async () => {
    const request = ++lastBalanceRequest.current;
    const loaded = await getBuyerBalance(offer.buyerId);
    if (request === lastBalanceRequest.current) setBalance(loaded);
  }, [offer.buyerId]);

  useEffect(() => {
    dialogRef.current?.showModal();
    // 버튼 대신 창에 포커스를 둔다. 점프하려고 누른 Space로 버튼이 눌리지 않게 한다.
    dialogRef.current?.focus();

    const timer = setTimeout(() => setCanBuy(true), BUY_DELAY_MS);
    return () => clearTimeout(timer);
  }, []);

  useEffect(() => {
    loadBalance();
    // 새 탭에서 충전하고 돌아오면 바로 살 수 있게 잔액을 다시 불러온다.
    window.addEventListener("focus", loadBalance);
    return () => window.removeEventListener("focus", loadBalance);
  }, [loadBalance]);

  const handleBuy = async () => {
    setIsBuying(true);
    const res = await purchaseProduct(offer, idempotencyKey);
    setIsBuying(false);
    if (res.ok) {
      onBought();
      return;
    }
    setFailure(res);
    if (isNotEnoughCoin(res.resultCode)) {
      // 창을 띄운 뒤 다른 곳에서 코인을 썼으면 잔액이 달라져 있다. 옛 잔액을 비워 서버의 오류를 먼저 보여 주고,
      // 다시 불러오면 충전 안내로 바뀐다. 기다리는 동안에도 창을 닫을 수 있다.
      setBalance(null);
      loadBalance();
    }
  };

  return (
    <dialog
      ref={dialogRef}
      tabIndex={-1}
      aria-labelledby="purchase-title"
      className="m-auto w-80 max-w-[calc(100%-2rem)] rounded-lg bg-white p-5 text-black outline-none backdrop:bg-black/50"
      onCancel={(e) => {
        // 결과를 보기 전에 Esc로 닫지 못하게 한다.
        if (isBuying) e.preventDefault();
      }}
      onClose={() => {
        // Esc를 연달아 누르면 브라우저가 위에서 막은 것을 무시하고 닫는다. 구매 중이면 다시 연다.
        if (isBuying) dialogRef.current?.showModal();
        else onClose();
      }}
    >
      <h2 id="purchase-title" className="text-lg font-bold">
        이 상품을 살까요?
      </h2>
      <p className="mt-3 break-words">{offer.name}</p>
      <p className="text-xl font-bold">{formatCoin(offer.price)}</p>
      {balance !== null && (
        <p className="mt-1 text-sm text-gray-600">
          내 잔액 {formatCoin(balance)}
        </p>
      )}
      {!isBuying && shortage > 0 && (
        <p role="status" className="mt-3 text-sm text-red-600">
          {formatCoin(shortage)}이 부족해요.{" "}
          {/* 이 탭에서 이동하면 플레이가 끊기므로 새 탭으로 연다. */}
          <Link
            href="/wallet/charge"
            target="_blank"
            rel="noopener noreferrer"
            className="text-blue-700 underline"
          >
            충전하기(새 탭)
          </Link>
        </p>
      )}
      {!isBuying && error && (
        <p role="alert" className="mt-3 text-sm text-red-600">
          {error}
        </p>
      )}
      <div className="mt-5 flex justify-end gap-2">
        <button
          className="rounded border border-gray-300 px-4 py-2 text-sm hover:bg-gray-100 disabled:opacity-50"
          disabled={isBuying}
          onClick={onClose}
        >
          취소
        </button>
        <button
          className="rounded bg-blue-600 px-4 py-2 text-sm text-white hover:bg-blue-700 disabled:opacity-50"
          disabled={!canBuy || isBuying || shortage > 0}
          onClick={handleBuy}
        >
          {isBuying ? "구매 중..." : "구매"}
        </button>
      </div>
    </dialog>
  );
}
