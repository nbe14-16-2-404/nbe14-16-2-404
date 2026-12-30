"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";

import { Suspense } from "react";

import { chargeFailNotice } from "@/domain/wallet/chargeResult";

/** 결제창에서 실패하거나 취소했을 때의 안내. 제목과 이유를 보여 준다. */
function FailMessage() {
  const { title, reason } = chargeFailNotice(useSearchParams().get("code"));

  return (
    <>
      <h1 className="text-xl font-bold">{title}</h1>
      <p>{reason}</p>
    </>
  );
}

// next.config.ts의 cacheComponents 설정에서는 주소 값(useSearchParams)을 읽는 화면을 Suspense로 감싸야 한다.
export default function Page() {
  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 p-4 text-center">
      <Suspense fallback={<p className="text-gray-500">불러오는 중</p>}>
        <FailMessage />
      </Suspense>
      <p>코인은 충전되지 않았어요.</p>
      <Link href="/wallet/charge" className="underline">
        다시 충전하기
      </Link>
    </div>
  );
}
