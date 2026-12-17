"use client";

type Props = {
  page: number;
  totalPages: number;
  onChange: (page: number) => void;
};

// 1부터 세는 페이지 번호 (PageDto.pageable.pageNumber 기준)
export default function Pagination({ page, totalPages, onChange }: Props) {
  if (totalPages <= 1) return null;

  const pages = Array.from({ length: totalPages }, (_, i) => i + 1);

  return (
    <nav className="flex justify-center gap-1" aria-label="페이지">
      <button
        type="button"
        onClick={() => onChange(page - 1)}
        disabled={page <= 1}
        className="px-3 py-1 rounded hover:bg-gray-100 disabled:opacity-30"
      >
        이전
      </button>
      {pages.map((p) => (
        <button
          key={p}
          type="button"
          onClick={() => onChange(p)}
          aria-current={p === page ? "page" : undefined}
          className={`px-3 py-1 rounded ${p === page ? "bg-gray-800 text-white" : "hover:bg-gray-100"}`}
        >
          {p}
        </button>
      ))}
      <button
        type="button"
        onClick={() => onChange(page + 1)}
        disabled={page >= totalPages}
        className="px-3 py-1 rounded hover:bg-gray-100 disabled:opacity-30"
      >
        다음
      </button>
    </nav>
  );
}
