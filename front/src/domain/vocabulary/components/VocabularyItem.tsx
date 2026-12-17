"use client";

import type { VocabularyDto } from "@/domain/vocabulary/types";

type Props = {
  vocabulary: VocabularyDto;
  disabled: boolean;
  onToggleMemorized: (vocabulary: VocabularyDto) => void;
  onDelete: (vocabulary: VocabularyDto) => void;
};

// 단어장 항목 한 줄: 암기 체크박스, 단어·뜻, 삭제 버튼
export default function VocabularyItem({
  vocabulary,
  disabled,
  onToggleMemorized,
  onDelete,
}: Props) {
  const { word, isMemorized } = vocabulary;

  return (
    <li className="flex items-start gap-3 px-3 py-3">
      <input
        type="checkbox"
        checked={isMemorized}
        disabled={disabled}
        onChange={() => onToggleMemorized(vocabulary)}
        className="mt-1 size-4"
        aria-label={`${word.name} 외움 표시`}
      />
      <div className="flex-1 min-w-0">
        <span
          className={`font-semibold ${isMemorized ? "text-gray-400 line-through" : ""}`}
        >
          {word.name}
        </span>
        <p className="text-sm text-gray-500 line-clamp-2">{word.meaning}</p>
      </div>
      <button
        type="button"
        onClick={() => onDelete(vocabulary)}
        disabled={disabled}
        className="px-2 py-1 text-gray-400 hover:text-red-600 disabled:opacity-50"
        aria-label={`${word.name} 삭제`}
        title="삭제"
      >
        🗑
      </button>
    </li>
  );
}
