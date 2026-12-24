import { useEffect, useRef, useState } from "react";

import {
  type GameReportReason,
  REPORT_DETAIL_MAX_LENGTH,
  REPORT_REASONS,
  reportGame,
} from "../api";

// 게임을 신고하는 창. 이유를 고르고 자세한 내용을 적는다.
export default function ReportDialog({
  gameId,
  onSent,
  onClose,
}: {
  gameId: number;
  onSent: () => void;
  onClose: () => void;
}) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const isSentRef = useRef(false);
  const [reason, setReason] = useState<GameReportReason | null>(null);
  const [detail, setDetail] = useState("");
  const [isSending, setIsSending] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    dialogRef.current?.showModal();
  }, []);

  const isDetailRequired = reason === "OTHER";

  const send = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reason) return;
    if (isDetailRequired && !detail.trim()) {
      setError("기타를 고르면 자세한 내용을 적어 주세요.");
      return;
    }

    setIsSending(true);
    setError("");
    const res = await reportGame(gameId, reason, detail);
    setIsSending(false);
    if (!res.ok) {
      setError(res.msg);
      return;
    }
    isSentRef.current = true;
    dialogRef.current?.close();
  };

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby="report-title"
      className="m-auto w-96 max-w-[calc(100%-2rem)] rounded-lg bg-white p-5 text-black backdrop:bg-black/50"
      onCancel={(e) => {
        // 결과를 보기 전에 Esc로 닫지 못하게 한다.
        if (isSending) e.preventDefault();
      }}
      onClose={() => {
        // Esc를 연달아 누르면 onCancel로 막아도 브라우저가 닫는다. 결과를 보여 주려고 다시 연다.
        if (isSentRef.current) onSent();
        else if (isSending) dialogRef.current?.showModal();
        else onClose();
      }}
    >
      <form onSubmit={send} className="flex flex-col gap-4">
        <h2 id="report-title" className="text-lg font-bold">
          이 게임을 신고할까요?
        </h2>

        <fieldset className="flex flex-col gap-1 text-sm">
          <legend className="mb-1 text-gray-500">이유</legend>
          {(Object.keys(REPORT_REASONS) as GameReportReason[]).map((key) => (
            <label key={key} className="flex items-center gap-2">
              <input
                type="radio"
                name="reason"
                required
                checked={reason === key}
                onChange={() => setReason(key)}
              />
              {REPORT_REASONS[key]}
            </label>
          ))}
        </fieldset>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-gray-500">
            자세한 내용{isDetailRequired ? "" : " (선택)"}
          </span>
          <textarea
            value={detail}
            onChange={(e) => setDetail(e.target.value)}
            required={isDetailRequired}
            maxLength={REPORT_DETAIL_MAX_LENGTH}
            rows={4}
            className="rounded border border-gray-300 p-2"
          />
        </label>

        <p className="text-xs text-gray-500">
          신고한 사람은 운영자만 볼 수 있어요. 이미 신고한 게임이면 새로 적은
          내용으로 바뀌어요.
        </p>

        {error && (
          <p role="alert" className="text-sm text-red-600">
            {error}
          </p>
        )}

        <div className="flex justify-end gap-2">
          <button
            type="button"
            onClick={() => dialogRef.current?.close()}
            disabled={isSending}
            className="rounded border border-gray-300 px-4 py-2 text-sm hover:bg-gray-100 disabled:opacity-50"
          >
            취소
          </button>
          <button
            type="submit"
            disabled={isSending}
            className="rounded bg-red-600 px-4 py-2 text-sm text-white hover:bg-red-700 disabled:opacity-50"
          >
            {isSending ? "보내는 중" : "신고"}
          </button>
        </div>
      </form>
    </dialog>
  );
}
