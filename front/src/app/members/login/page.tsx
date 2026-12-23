"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";

import { useState } from "react";

import SocialLoginLinks from "@/global/auth/components/SocialLoginLinks";
import withLogout from "@/global/auth/hoc/withLogout";
import { useAuthContext } from "@/global/auth/hooks/useAuth";
import { joinUrl } from "@/global/auth/nextPath";
import { useNextPath } from "@/global/auth/useNextPath";
import client from "@/global/backend/client";

export default withLogout(function Page() {
  const router = useRouter();
  // 로그인한 뒤 돌아갈 곳. 공유받은 게임 링크로 들어왔다가 로그인하러 온 경우다. 없으면 홈으로 간다.
  const next = useNextPath();
  const { setLoginMember } = useAuthContext();
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = (e: React.SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();

    const form = e.currentTarget;

    const usernameInput = form.elements.namedItem(
      "username",
    ) as HTMLInputElement;
    const passwordInput = form.elements.namedItem(
      "password",
    ) as HTMLInputElement;

    usernameInput.value = usernameInput.value.trim();

    if (usernameInput.value.length === 0) {
      alert("아이디를 입력해주세요.");
      usernameInput.focus();
      return;
    }

    if (usernameInput.value.length < 2) {
      alert("아이디를 2자 이상 입력해주세요.");
      usernameInput.focus();
      return;
    }

    // 비밀번호는 다듬지 않고 입력한 그대로 보낸다. 가입할 때도 그대로 저장하므로,
    // 여기서 앞뒤 공백을 지우면 공백이 든 비밀번호로 가입한 사람이 로그인하지 못한다.
    if (passwordInput.value.length === 0) {
      alert("비밀번호를 입력해주세요.");
      passwordInput.focus();
      return;
    }

    if (passwordInput.value.length < 2) {
      alert("비밀번호를 2자 이상 입력해주세요.");
      passwordInput.focus();
      return;
    }

    // 더블클릭으로 로그인 요청이 두 번 가지 않게 요청 중에는 버튼을 막는다.
    if (isSubmitting) return;
    setIsSubmitting(true);

    client
      .POST("/api/v1/members/login", {
        body: {
          username: usernameInput.value,
          password: passwordInput.value,
        },
      })
      .then((res) => {
        if (res.error) {
          alert(res.error.msg);
          setIsSubmitting(false);
          return;
        }

        setLoginMember(res.data.data.item);

        alert(res.data.msg);
        router.replace(next ?? "/");
      })
      .catch(() => {
        // 서버가 꺼져 있거나 네트워크 오류일 때 버튼이 계속 잠기지 않게 푼다.
        alert("로그인하지 못했어요. 잠시 후 다시 시도해 주세요.");
        setIsSubmitting(false);
      });
  };

  return (
    <div className="flex flex-1 flex-col gap-4 p-4">
      <h1 className="sr-only">로그인</h1>

      <form className="flex flex-col gap-3" onSubmit={handleSubmit}>
        <input
          className="rounded border border-gray-300 p-3"
          type="text"
          name="username"
          placeholder="아이디"
          aria-label="아이디"
          autoComplete="username"
          autoFocus
          maxLength={30}
        />
        <input
          className="rounded border border-gray-300 p-3"
          type="password"
          name="password"
          placeholder="비밀번호"
          aria-label="비밀번호"
          autoComplete="current-password"
          maxLength={30}
        />
        <button
          className="rounded bg-gray-700 p-3 text-white hover:bg-gray-800 disabled:opacity-50"
          type="submit"
          disabled={isSubmitting}
        >
          {isSubmitting ? "로그인하는 중..." : "로그인"}
        </button>
      </form>

      <p className="text-center text-sm text-gray-500">
        계정이 없나요?{" "}
        <Link href={joinUrl(next)} className="underline">
          회원가입
        </Link>
      </p>

      <div className="flex items-center gap-3 text-sm text-gray-400">
        <span className="h-px flex-1 bg-gray-300" />
        또는
        <span className="h-px flex-1 bg-gray-300" />
      </div>

      <SocialLoginLinks next={next} />

      <Link
        href="/"
        className="mt-auto pt-4 text-center text-sm text-gray-500 underline"
      >
        게스트로 계속하기
      </Link>
    </div>
  );
});
