"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import Pagination from "@/domain/vocabulary/components/Pagination";
import {
  LEDGER_TYPE_LABELS,
  type LedgerPage,
  formatCoin,
  formatSignedCoin,
  getLedger,
  getWallet,
} from "@/domain/wallet/api";
import withLogin from "@/global/auth/hoc/withLogin";

const PAGE_SIZE = 20;

// 거래 시각에는 시간대가 붙어 온다 (예: 2027-01-13T03:00:00Z). 보는 사람의 시간대로 바꿔 보여 준다.
const formatDateTime = (dateTime: string) =>
  new Date(dateTime).toLocaleString("ko-KR", {
    dateStyle: "short",
    timeStyle: "short",
  });

// 지갑 화면. 내 어의코인 잔액과 거래 내역을 보여 준다. 충전은 /wallet/charge에서 한다.
export default withLogin(function Page() {
  const [balance, setBalance] = useState<number | null>(null);
  const [ledger, setLedger] = useState<LedgerPage | null>(null);
  const [page, setPage] = useState(1);
  const [errorMsg, setErrorMsg] = useState("");
  // "다시 시도"나 쪽 번호를 누를 때마다 올려서 다시 불러온다.
  const [reloadCount, setReloadCount] = useState(0);

  useEffect(() => {
    let ignore = false;

    // 잔액과 거래 내역을 함께 요청해서 둘이 어긋날 가능성을 줄인다.
    // 두 요청은 서버에서 따로 처리되므로 같은 시점의 값이라는 보장은 없다. 그사이 거래가 생기면
    // 잔액과 맨 위 거래의 "거래 뒤 잔액"이 다를 수 있고, 다시 불러오면 맞춰진다.
    Promise.all([getWallet(), getLedger(page, PAGE_SIZE)]).then(
      ([walletRes, ledgerRes]) => {
        if (ignore) return;

        // 둘 다 성공했을 때만 바꾼다. 한쪽만 바꾸면 새 잔액과 예전 목록이 섞여 보인다.
        // 실패하면 앞서 받은 잔액과 목록을 그대로 둔다. 지우면 다른 쪽으로 돌아갈 방법이 없어진다.
        if (!walletRes.ok) {
          setErrorMsg(walletRes.msg);
          return;
        }

        if (!ledgerRes.ok) {
          setErrorMsg(ledgerRes.msg);
          return;
        }

        setBalance(walletRes.data.balance);
        setLedger(ledgerRes.data);
        setErrorMsg("");
      },
    );

    return () => {
      ignore = true;
    };
  }, [page, reloadCount]);

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">지갑</h1>

      <div className="flex items-center justify-between gap-3 rounded-lg border border-gray-300 p-4">
        <div className="flex flex-col gap-1">
          <span className="text-sm text-gray-500">내 잔액</span>
          <span className="text-2xl font-bold">
            {balance === null ? "-" : formatCoin(balance)}
          </span>
        </div>
        <Link
          href="/wallet/charge"
          className="shrink-0 rounded bg-gray-700 px-4 py-2 text-white hover:bg-gray-800"
        >
          충전
        </Link>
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

      <div className="flex items-baseline justify-between">
        <h2 className="font-bold">거래 내역</h2>
        {ledger && (
          <span className="text-sm text-gray-500">
            {ledger.pageable.totalElements}건
          </span>
        )}
      </div>

      {!ledger && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {ledger && ledger.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          아직 거래 내역이 없어요.
        </p>
      )}

      {ledger && ledger.content.length > 0 && (
        <ul className="divide-y rounded border">
          {ledger.content.map((entry) => (
            <li
              key={entry.id}
              className="flex items-center justify-between gap-3 p-3"
            >
              <div className="flex min-w-0 flex-col gap-0.5">
                <span className="font-bold">
                  {LEDGER_TYPE_LABELS[entry.type]}
                </span>
                <span className="text-xs text-gray-500">
                  {formatDateTime(entry.createdAt)}
                </span>
              </div>
              <div className="flex shrink-0 flex-col items-end gap-0.5">
                <span
                  className={`font-bold ${entry.amount > 0 ? "text-blue-700" : "text-red-600"}`}
                >
                  {formatSignedCoin(entry.amount)}
                </span>
                <span className="text-xs text-gray-500">
                  잔액 {formatCoin(entry.balanceAfter)}
                </span>
              </div>
            </li>
          ))}
        </ul>
      )}

      {ledger && (
        <Pagination
          // 강조는 실제로 받은 쪽에 맞춘다. 불러오기에 실패하면 목록이 이전 쪽 그대로라서다.
          page={ledger.pageable.pageNumber}
          totalPages={ledger.pageable.totalPages}
          // 실패한 쪽을 다시 눌러도 불러오게 한다. page만 바꾸면 같은 값이라 아무 일도 일어나지 않는다.
          onChange={(nextPage) => {
            setPage(nextPage);
            setReloadCount((count) => count + 1);
          }}
        />
      )}
    </div>
  );
});
