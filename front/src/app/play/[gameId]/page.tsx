import { Suspense } from "react";

import PlayPage from "./PlayPage";

// next.config.ts의 cacheComponents 설정에서는 주소 값(useParams)을 읽는 화면을 Suspense로 감싸야 한다.
export default function Page() {
  return (
    <Suspense
      fallback={
        <div className="flex flex-1 items-center justify-center">
          불러오는 중...
        </div>
      }
    >
      <PlayPage />
    </Suspense>
  );
}
