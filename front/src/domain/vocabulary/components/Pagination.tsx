"use client";

type Props = {
  page: number;
  totalPages: number;
  onChange: (page: number) => void;
};

// 한 번에 보여 줄 쪽 번호 수. 쪽이 많아도 한 줄을 넘지 않게 한다.
const MAX_VISIBLE = 5;

// 1부터 세는 페이지 번호 (PageDto.pageable.pageNumber 기준)
export default function Pagination({ page, totalPages, onChange }: Props) {
  if (totalPages <= 1) return null;

  // 현재 쪽을 가운데에 두고, 처음·끝에 가까우면 그쪽으로 붙인다.
  const count = Math.min(MAX_VISIBLE, totalPages);
  const start = Math.min(
    Math.max(1, page - Math.floor(count / 2)),
    totalPages - count + 1,
  );
  const pages = Array.from({ length: count }, (_, i) => start + i);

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
