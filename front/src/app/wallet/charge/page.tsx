"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import { formatCoin } from "@/domain/wallet/api";
import {
  CHARGE_PACKAGES,
  type ChargePackage,
  createPayment,
  formatKrw,
} from "@/domain/wallet/paymentApi";
import {
  isTossReady,
  isUserCancel,
  openTossPayment,
} from "@/domain/wallet/toss";
import withLogin from "@/global/auth/hoc/withLogin";

/** 충전 화면. 상품을 고르면 주문을 만들고 토스 결제창을 띄운다. */
export default withLogin(function Page() {
  const [selected, setSelected] = useState<ChargePackage>("KRW_1000");
  const [isPaying, setIsPaying] = useState(false);
  const [errorMsg, setErrorMsg] = useState("");

  // 모바일은 결제창이 이 화면을 대신해 열린다. "뒤로 가기"로 오면 브라우저가 떠날 때 화면을 그대로 되살리기도 한다.
  // 그때 "결제 진행 중"으로 잠긴 버튼을 푼다. pageshow는 처음 열 때도 오므로, 되살아난 화면(persisted)인지 확인한다.
  useEffect(() => {
    const unlock = (e: PageTransitionEvent) => {
      if (e.persisted) setIsPaying(false);
    };
    window.addEventListener("pageshow", unlock);
    return () => window.removeEventListener("pageshow", unlock);
  }, []);

  const pay = async () => {
    // 결제할 수 없는 상태에서 주문만 쌓이지 않게 먼저 막는다.
    if (!isTossReady) {
      setErrorMsg("지금은 코인을 충전할 수 없어요.");
      return;
    }

    setIsPaying(true);
    setErrorMsg("");

    const res = await createPayment(selected);

    if (!res.ok) {
      setErrorMsg(res.msg);
      setIsPaying(false);
      return;
    }

    try {
      await openTossPayment(res.data);
    } catch (error) {
      if (!isUserCancel(error))
        setErrorMsg("결제창을 열지 못했어요. 잠시 후 다시 시도해 주세요.");
    }

    // 창을 닫고 돌아온 회원이 다시 결제할 수 있게 버튼을 푼다.
    setIsPaying(false);
  };

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">코인 충전</h1>

      <p className="rounded bg-gray-100 p-3 text-sm text-gray-700">
        테스트 결제예요. 실제로 돈이 나가지 않아요.
      </p>

      {/* 결제 중에 상품을 바꾸면 화면과 주문이 달라지므로 함께 잠근다. */}
      <fieldset disabled={isPaying} className="flex flex-col gap-2">
        <legend className="mb-2 font-bold">충전할 코인</legend>
        {CHARGE_PACKAGES.map((item) => (
          <label
            key={item.id}
            className="flex cursor-pointer items-center gap-3 rounded-lg border border-gray-300 p-4 has-checked:border-gray-700 has-checked:bg-gray-50"
          >
            <input
              type="radio"
              name="chargePackage"
              value={item.id}
              checked={selected === item.id}
              onChange={() => setSelected(item.id)}
            />
            <span className="font-bold">{formatCoin(item.coins)}</span>
            <span className="ml-auto">{formatKrw(item.amountKrw)}</span>
          </label>
        ))}
      </fieldset>

      {errorMsg && (
        <p role="alert" className="text-red-600">
          {errorMsg}
        </p>
      )}

      <button
        type="button"
        onClick={pay}
        disabled={isPaying}
        className="rounded bg-gray-700 p-3 text-white hover:bg-gray-800 disabled:opacity-50"
      >
        {isPaying ? "결제 진행 중" : "결제하기"}
      </button>

      <Link href="/wallet" className="text-center text-sm underline">
        지갑으로
      </Link>
    </div>
  );
});
