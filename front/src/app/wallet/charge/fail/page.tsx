"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";

import { Suspense } from "react";

/** 결제창에서 실패하거나 취소했을 때의 안내. 토스가 주소에 붙여 준 code로 문구를 고른다. */
function FailMessage() {
  // 주소의 message는 누구나 바꿔 넣을 수 있어 화면에 그대로 보여 주지 않는다.
  const isCanceled = useSearchParams().get("code") === "PAY_PROCESS_CANCELED";

  return (
    <h1 className="text-xl font-bold">
      {isCanceled ? "결제를 취소했어요" : "결제하지 못했어요"}
    </h1>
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
