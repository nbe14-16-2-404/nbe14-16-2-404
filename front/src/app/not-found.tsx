import Link from "next/link";

import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "페이지를 찾을 수 없어요 | 어의없네",
};

/** 없는 주소로 들어왔을 때 보여 주는 화면. 파일 이름은 Next.js가 정한 규칙이다. */
export default function NotFound() {
  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 p-6 text-center">
      {/* 바로 아래에 같은 뜻의 글이 있어, 화면 낭독기는 이미지를 건너뛰게 한다 */}
      <img
        src="/brand/sejong.png"
        alt=""
        width={333}
        height={560}
        className="h-64 w-auto"
      />
      <h1 className="text-xl font-bold">어의없게도 이 페이지는 없어요</h1>
      <p className="text-sm text-gray-500">
        주소가 바뀌었거나 사라진 페이지예요.
      </p>
      <Link
        href="/"
        className="rounded bg-gray-700 px-4 py-2 text-white hover:bg-gray-800"
      >
        홈으로 가기
      </Link>
    </div>
  );
}
