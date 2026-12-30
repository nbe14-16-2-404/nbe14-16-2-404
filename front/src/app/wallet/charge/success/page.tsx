"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";

import { Suspense, useEffect, useState } from "react";

import type { Result } from "@/domain/studio/api";
import { formatCoin } from "@/domain/wallet/api";
import {
  canRetryConfirm,
  readChargeParams,
} from "@/domain/wallet/chargeResult";
import { type PaymentDto, confirmPayment } from "@/domain/wallet/paymentApi";
import withLogin from "@/global/auth/hoc/withLogin";

/** 결제창 인증 뒤 돌아오는 화면. 주소의 값으로 승인을 요청하고 결과를 보여 준다. */
const ChargeSuccess = withLogin(function ChargeSuccess() {
  const searchParams = useSearchParams();
  const isValid = readChargeParams(searchParams) !== null;

  // null이면 승인 결과를 기다리는 중이다.
  const [result, setResult] = useState<Result<PaymentDto> | null>(null);
  // "다시 확인"을 누를 때마다 올려서 승인을 다시 요청한다.
  const [retryCount, setRetryCount] = useState(0);

  useEffect(() => {
    const params = readChargeParams(searchParams);
    if (!params) return;

    let ignore = false;

    // 새로고침해서 같은 요청이 다시 가도 서버가 코인을 한 번만 넣는다.
    confirmPayment(params).then((res) => {
      if (!ignore) setResult(res);
    });

    return () => {
      ignore = true;
    };
  }, [searchParams, retryCount]);

  if (!isValid)
    return (
      <>
        <p role="alert">결제 정보가 올바르지 않아요.</p>
        <Link href="/wallet" className="underline">
          지갑으로
        </Link>
      </>
    );

  if (!result)
    return <p role="status">결제를 확인하고 있어요. 창을 닫지 마세요.</p>;

  if (result.ok)
    return (
      <>
        <h1 className="text-xl font-bold">
          {formatCoin(result.data.coins)}을 충전했어요
        </h1>
        <Link
          href="/wallet"
          className="rounded bg-gray-700 px-6 py-3 text-white hover:bg-gray-800"
        >
          지갑으로
        </Link>
      </>
    );

  // 돈이 나갔는지 모르는 상태다. 두 번 결제하지 않도록 새 충전 대신 다시 확인하게 한다.
  if (canRetryConfirm(result.resultCode))
    return (
      <>
        <h1 className="text-xl font-bold">결제 결과를 확인하지 못했어요</h1>
        <p role="alert" className="text-red-600">
          {result.msg}
        </p>
        <p>새로 결제하지 말고 다시 확인해 주세요.</p>
        <button
          type="button"
          onClick={() => {
            setResult(null);
            setRetryCount((count) => count + 1);
          }}
          className="rounded bg-gray-700 px-6 py-3 text-white hover:bg-gray-800"
        >
          다시 확인
        </button>
      </>
    );

  return (
    <>
      <h1 className="text-xl font-bold">충전하지 못했어요</h1>
      <p role="alert" className="text-red-600">
        {result.msg}
      </p>
      <Link href="/wallet/charge" className="underline">
        다시 충전하기
      </Link>
    </>
  );
});

// next.config.ts의 cacheComponents 설정에서는 주소 값(useSearchParams)을 읽는 화면을 Suspense로 감싸야 한다.
export default function Page() {
  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 p-4 text-center">
      <Suspense fallback={<p className="text-gray-500">불러오는 중</p>}>
        <ChargeSuccess />
      </Suspense>
    </div>
  );
}
