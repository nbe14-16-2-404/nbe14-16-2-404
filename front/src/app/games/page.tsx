"use client";

import { useRouter } from "next/navigation";

import { useEffect, useState } from "react";

import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type Difficulty = components["schemas"]["GameStartReqBody"]["difficulty"];

// 고를 수 있는 난이도. 화면에는 이 순서대로 나온다.
const DIFFICULTIES: {
  value: Difficulty;
  label: string;
  description: string;
}[] = [
  {
    value: "EASY",
    label: "쉬움",
    description: "봇이 쉬운 단어만 내고, 가끔 단어를 못 이어요.",
  },
  {
    value: "HARD",
    label: "어려움",
    description: "봇이 사전의 모든 단어에서 골라요.",
  },
];

// 대전 시작 화면. 메인 화면(①)의 "게스트로 바로 시작" / "로그인하고 시작" 버튼은 이 주소로 연결하면 된다.
export default function Page() {
  const router = useRouter();
  const [isStarting, setIsStarting] = useState(false);
  // 봇의 단어가 너무 어렵다는 의견이 있어서 쉬움을 먼저 골라 둔다.
  const [difficulty, setDifficulty] = useState<Difficulty>("EASY");

  // 대전 화면으로 넘어가도 이 화면의 상태는 버려지지 않고 숨겨진 채 남는다. (next.config의 cacheComponents)
  // 그대로 두면 "다시 하기"로 돌아왔을 때 버튼이 "시작하는 중..."으로 잠겨 있으므로, 화면이 숨겨질 때 풀어 둔다.
  // 고른 난이도는 일부러 되돌리지 않는다. 어려움으로 한 판 하고 돌아온 사람은 다시 어려움으로 할 가능성이 높다.
  // (새로 고치거나 주소로 다시 들어오면 쉬움부터 시작한다)
  useEffect(() => {
    return () => setIsStarting(false);
  }, []);

  const start = () => {
    // 더블클릭으로 대전이 두 번 시작되지 않게 요청 중에는 버튼을 막는다.
    if (isStarting) return;
    setIsStarting(true);

    client
      .POST("/api/v1/games", { body: { difficulty } })
      .then((res) => {
        if (res.error) {
          alert(res.error.msg);
          setIsStarting(false);
          return;
        }

        router.replace(`/games/${res.data.data.id}`);
      })
      .catch(() => {
        // 서버가 꺼져 있거나 네트워크 오류일 때 버튼이 계속 잠기지 않게 푼다.
        alert("대전을 시작하지 못했어요. 잠시 후 다시 시도해 주세요.");
        setIsStarting(false);
      });
  };

  return (
    <div className="flex-grow flex flex-col items-center justify-center gap-4 p-4">
      <h1 className="text-xl font-bold">세종 봇과 끝말잇기</h1>
      <p className="text-gray-500">
        진행 중인 대전이 있으면 기권패로 정리되고 새 대전이 시작돼요.
      </p>
      <fieldset className="w-full max-w-sm" disabled={isStarting}>
        <legend className="mb-2 text-sm font-bold">난이도</legend>
        <div className="flex gap-2">
          {DIFFICULTIES.map(({ value, label }) => (
            // 라디오 버튼은 화면에서 숨기고(sr-only) 라벨을 버튼처럼 보이게 한다. 키보드와 화면 낭독기는 그대로 쓸 수 있다.
            <label
              key={value}
              className="flex-1 cursor-pointer rounded border border-gray-300 p-3 text-center has-[:checked]:border-gray-700 has-[:checked]:bg-gray-700 has-[:checked]:text-white has-[:focus-visible]:outline has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:disabled]:cursor-default has-[:disabled]:opacity-50"
            >
              <input
                type="radio"
                name="difficulty"
                className="sr-only"
                value={value}
                checked={difficulty === value}
                onChange={() => setDifficulty(value)}
                // 아래 설명은 고른 난이도의 것만 보이므로, 고른 쪽에만 연결한다. 화면 낭독기가 이름과 함께 설명을 읽는다.
                aria-describedby={
                  difficulty === value ? "difficulty-description" : undefined
                }
              />
              {label}
            </label>
          ))}
        </div>
        <p id="difficulty-description" className="mt-2 text-sm text-gray-500">
          {DIFFICULTIES.find(({ value }) => value === difficulty)?.description}
        </p>
      </fieldset>
      <button
        className="w-full max-w-sm rounded bg-gray-700 p-3 text-white disabled:opacity-50"
        onClick={start}
        disabled={isStarting}
      >
        {isStarting ? "시작하는 중..." : "대전 시작"}
      </button>
    </div>
  );
}
