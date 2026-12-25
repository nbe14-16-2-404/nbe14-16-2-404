import { Suspense } from "react";

import GameListPage from "./GameListPage";

// next.config.ts의 cacheComponents 설정에서는 주소 값(useSearchParams)을 읽는 화면을 Suspense로 감싸야 한다.
export default function Page() {
  return (
    <Suspense fallback={<p className="p-4 text-gray-500">불러오는 중</p>}>
      <GameListPage />
    </Suspense>
  );
}
