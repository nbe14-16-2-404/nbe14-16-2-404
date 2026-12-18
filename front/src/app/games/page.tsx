"use client";

import { useRouter } from "next/navigation";

import { useState } from "react";

import client from "@/global/backend/client";

// 대전 시작 화면. 메인 화면(①)의 "게스트로 바로 시작" / "로그인하고 시작" 버튼은 이 주소로 연결하면 된다.
export default function Page() {
  const router = useRouter();
  const [isStarting, setIsStarting] = useState(false);

  const start = () => {
    // 더블클릭으로 대전이 두 번 시작되지 않게 요청 중에는 버튼을 막는다.
    if (isStarting) return;
    setIsStarting(true);

    client
      .POST("/api/v1/games")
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
      <h1 className="text-xl font-bold">봇과 끝말잇기</h1>
      <p className="text-gray-500">
        진행 중인 대전이 있으면 기권패로 정리되고 새 대전이 시작돼요.
      </p>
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
