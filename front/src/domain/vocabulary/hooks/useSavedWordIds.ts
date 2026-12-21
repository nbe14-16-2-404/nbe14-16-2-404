"use client";

import { useEffect, useState } from "react";

import { getSavedWordIds } from "@/domain/vocabulary/api";
import { useAuthContext } from "@/global/auth/hooks/useAuth";

// 서버가 한 번에 받는 단어 ID 개수 상한 (ApiV1VocabularyController.getSavedWordIds)
const MAX_WORD_IDS = 200;

const EMPTY: ReadonlySet<number> = new Set();

// 주어진 단어 중 내 단어장에 이미 있는 단어의 ID를 돌려준다.
// ③ 대전·④ 결과 화면에서 SaveWordButton의 initialSaved를 정할 때 쓴다.
// 게스트이거나 enabled가 false면 요청하지 않고 빈 집합을 돌려준다.
// 실패하면 빈 집합 그대로 둔다. 버튼은 "저장"으로 보이고, 눌러도 409-2를 "저장됨"으로 처리하므로 동작은 맞다.
export default function useSavedWordIds(
  wordIds: number[],
  enabled = true,
): ReadonlySet<number> {
  const { isLogin } = useAuthContext();
  const [savedWordIds, setSavedWordIds] = useState<ReadonlySet<number>>(EMPTY);

  // 턴이 늘 때마다 배열이 새로 만들어져도, 단어 구성이 같으면 다시 묻지 않게 문자열 키로 비교한다.
  const uniqueIds = [...new Set(wordIds)].slice(-MAX_WORD_IDS);
  const key = uniqueIds.join(",");
  const shouldFetch = enabled && isLogin && uniqueIds.length > 0;

  useEffect(() => {
    if (!shouldFetch) return;

    let ignore = false;

    getSavedWordIds(key.split(",").map(Number)).then((res) => {
      if (ignore || res.error) return;

      setSavedWordIds(new Set(res.data));
    });

    return () => {
      ignore = true;
    };
  }, [key, shouldFetch]);

  return shouldFetch ? savedWordIds : EMPTY;
}
