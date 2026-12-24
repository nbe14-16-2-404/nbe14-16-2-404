import { useEffect, useRef } from "react";

import { editorUrl } from "@/domain/studio/api";

// 에디터(정적 파일)와 같은 규칙으로 오류 위치를 읽는다.
import { parseErrorLocation } from "../../../../public/studio/error-location.js";
import type { HudState } from "../hudState";
import type { KeyLabel, StatRow } from "../messages";

const TOAST_MS = 4000;

// 순위표. 스크립트가 player.setStat으로 정한 값이 열이 된다.
export function Leaderboard({ rows, myId }: { rows: StatRow[]; myId: string }) {
  const columns = [...new Set(rows.flatMap((row) => Object.keys(row.stats)))];

  return (
    <table className="bg-black/55 text-sm whitespace-nowrap text-white">
      <thead className="bg-black/35">
        <tr>
          {["플레이어", ...columns].map((name) => (
            <th key={name} className="px-3 py-1 text-left">
              {name}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr key={row.id} className={row.id === myId ? "text-amber-200" : ""}>
            <td className="px-3 py-1">{row.name}</td>
            {columns.map((name) => (
              <td key={name} className="px-3 py-1">
                {String(row.stats[name] ?? "")}
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

// 스크립트가 받는 키의 설명. 많이 등록해도 채팅을 밀어 올리지 않게 다섯 줄까지만 보인다.
export function KeyLabels({ labels }: { labels: KeyLabel[] }) {
  return (
    <ul
      aria-label="게임 키"
      className="flex max-h-31 w-fit max-w-full flex-wrap gap-x-3 gap-y-1 overflow-hidden rounded bg-black/50 px-3 py-1 text-xs"
    >
      {labels.map(({ key, label }) => (
        <li key={key} className="flex h-5 max-w-full items-center gap-1">
          <kbd className="flex size-5 shrink-0 items-center justify-center rounded border border-white/60 font-sans font-bold">
            {key}
          </kbd>
          <span className="truncate">{label}</span>
        </li>
      ))}
    </ul>
  );
}

export function Toast({ text, onDone }: { text: string; onDone: () => void }) {
  const onDoneRef = useRef(onDone);

  // 처음 뜬 때부터 한 번만 센다. 다른 알림이 와서 다시 그려져도 시간을 새로 세지 않는다.
  useEffect(() => {
    const timer = setTimeout(() => onDoneRef.current(), TOAST_MS);
    return () => clearTimeout(timer);
  }, []);

  return (
    <p className="rounded-full bg-black/70 px-4 py-2 text-white">{text}</p>
  );
}

// 채팅은 서버로 보내고, 서버가 모두에게 돌려준다. 끝말잇기는 이 채팅으로 단어를 받는다.
export function ChatInput({
  onSend,
  onClose,
}: {
  onSend: (text: string) => void;
  onClose: () => void;
}) {
  const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === "Escape") onClose();
    // 한글을 조합하는 중의 Enter는 글자를 확정하는 것이라 보내지 않는다.
    if (e.key !== "Enter" || e.nativeEvent.isComposing) return;

    const text = e.currentTarget.value.trim();
    if (text) onSend(text);
    onClose();
  };

  return (
    <input
      autoFocus
      className="rounded border border-blue-500 bg-white/95 px-3 py-2 text-sm outline-none"
      aria-label="채팅"
      placeholder="채팅 입력 후 Enter (Esc 취소)"
      maxLength={100}
      onKeyDown={handleKeyDown}
      onBlur={onClose}
    />
  );
}

// 오류 끝의 "(shop.js:12)"를 누르면 에디터에서 그 줄을 연다.
function ScriptErrorText({ gameId, text }: { gameId: number; text: string }) {
  const { text: message, name, line } = parseErrorLocation(text);
  if (!name) return text;

  return (
    <>
      {message} ({/* 에디터는 정적 파일이라 <Link>로 열 수 없다. */}
      <a
        href={editorUrl(gameId, { name, line })}
        title="에디터에서 보기"
        className="font-bold underline hover:text-white"
      >
        {name}.js{line ? `:${line}` : ""}
      </a>
      )
    </>
  );
}

export function ScriptConsole({
  gameId,
  logs,
  onClose,
}: {
  gameId: number;
  logs: HudState["logs"];
  onClose: () => void;
}) {
  const endRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    endRef.current?.scrollIntoView({ block: "nearest" });
  }, [logs]);

  return (
    <section
      aria-label="서버 스크립트 콘솔"
      className="flex max-h-56 w-[26rem] max-w-full flex-col rounded-lg bg-slate-900/85 text-xs text-gray-200"
    >
      <div className="flex items-center justify-between border-b border-gray-600 px-2 py-1">
        서버 스크립트 콘솔
        <button
          className="rounded px-2 py-1 hover:bg-white/10"
          onClick={onClose}
        >
          닫기
        </button>
      </div>
      <div className="overflow-y-auto p-2 font-mono break-all whitespace-pre-wrap">
        {logs.map((log) => (
          <p
            key={log.key}
            className={log.level === "error" ? "text-red-300" : ""}
          >
            {/* print로 남긴 글은 위치처럼 생겼어도 링크로 만들지 않는다 */}
            {log.level === "error" ? (
              <ScriptErrorText gameId={gameId} text={log.text} />
            ) : (
              log.text
            )}
          </p>
        ))}
        <div ref={endRef} />
      </div>
    </section>
  );
}
