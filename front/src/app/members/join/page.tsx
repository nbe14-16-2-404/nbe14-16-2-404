"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";

import { useState } from "react";

import SocialLoginLinks from "@/global/auth/components/SocialLoginLinks";
import withLogout from "@/global/auth/hoc/withLogout";
import { loginUrl } from "@/global/auth/nextPath";
import { useNextPath } from "@/global/auth/useNextPath";
import client from "@/global/backend/client";

// 백엔드(MemberJoinReqBody)와 같은 규칙: 아이디·비밀번호·닉네임 모두 2~30자
const MIN_LENGTH = 2;
const MAX_LENGTH = 30;

// 서버는 비밀번호를 BCrypt로 암호화하는데, BCrypt는 UTF-8 기준 72바이트까지만 받는다.
// 한글은 한 글자가 3바이트라 30자 제한 안이어도 25자부터는 넘는다.
const PASSWORD_MAX_BYTES = 72;

const INPUT_CLASS = "rounded border border-gray-300 p-3";

// 회원가입 화면. 가입에 성공하면 로그인 화면으로 보낸다. (가입만으로는 로그인되지 않는다)
export default withLogout(function Page() {
  const router = useRouter();
  // 로그인 화면에서 넘겨받은 "로그인한 뒤 돌아갈 곳". 가입한 뒤 로그인 화면으로 다시 넘긴다.
  const next = useNextPath();
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = (e: React.SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();

    const input = (name: string) =>
      e.currentTarget.elements.namedItem(name) as HTMLInputElement;

    const usernameInput = input("username");
    const passwordInput = input("password");
    const passwordConfirmInput = input("passwordConfirm");
    const nicknameInput = input("nickname");

    usernameInput.value = usernameInput.value.trim();
    nicknameInput.value = nicknameInput.value.trim();

    // 비밀번호는 다듬지 않는다. 입력한 그대로 저장되고, 로그인할 때도 그대로 비교한다.
    // 입력란을 위에서부터 검사해서, 처음 틀린 곳을 알려 주고 그 입력란으로 보낸다.
    const fields = [
      { input: usernameInput, label: "아이디를" },
      { input: passwordInput, label: "비밀번호를" },
      { input: nicknameInput, label: "닉네임을" },
    ];

    for (const { input, label } of fields) {
      if (input.value.length < MIN_LENGTH) {
        alert(`${label} ${MIN_LENGTH}자 이상 입력해주세요.`);
        input.focus();
        return;
      }
    }

    if (
      new TextEncoder().encode(passwordInput.value).length > PASSWORD_MAX_BYTES
    ) {
      alert(
        "비밀번호가 너무 길어요. 한글은 24자까지, 영문·숫자는 30자까지 쓸 수 있어요.",
      );
      passwordInput.focus();
      return;
    }

    if (passwordInput.value !== passwordConfirmInput.value) {
      alert("비밀번호가 서로 달라요. 다시 확인해주세요.");
      passwordConfirmInput.focus();
      return;
    }

    // 더블클릭으로 가입 요청이 두 번 가지 않게 요청 중에는 버튼을 막는다.
    if (isSubmitting) return;
    setIsSubmitting(true);

    client
      .POST("/api/v1/members", {
        body: {
          username: usernameInput.value,
          password: passwordInput.value,
          nickname: nicknameInput.value,
        },
      })
      .then((res) => {
        if (res.error) {
          // 아이디 중복(409-1), 쓸 수 없는 아이디(400-1) 등은 서버의 안내 문구를 그대로 보여 준다.
          alert(res.error.msg);
          setIsSubmitting(false);
          usernameInput.focus();
          return;
        }

        alert(`${res.data.msg}\n로그인해 주세요.`);
        router.replace(loginUrl(next));
      })
      .catch(() => {
        // 서버가 꺼져 있거나 네트워크 오류일 때 버튼이 계속 잠기지 않게 푼다.
        alert("가입하지 못했어요. 잠시 후 다시 시도해 주세요.");
        setIsSubmitting(false);
      });
  };

  return (
    <div className="flex flex-1 flex-col gap-4 p-4">
      <h1 className="text-lg font-bold">회원가입</h1>

      <form className="flex flex-col gap-3" onSubmit={handleSubmit}>
        <input
          className={INPUT_CLASS}
          type="text"
          name="username"
          placeholder="아이디 (2~30자)"
          aria-label="아이디"
          autoComplete="username"
          autoFocus
          maxLength={MAX_LENGTH}
        />
        <input
          className={INPUT_CLASS}
          type="password"
          name="password"
          placeholder="비밀번호 (2~30자, 한글은 24자까지)"
          aria-label="비밀번호"
          autoComplete="new-password"
          maxLength={MAX_LENGTH}
        />
        <input
          className={INPUT_CLASS}
          type="password"
          name="passwordConfirm"
          placeholder="비밀번호 확인"
          aria-label="비밀번호 확인"
          autoComplete="new-password"
          maxLength={MAX_LENGTH}
        />
        <input
          className={INPUT_CLASS}
          type="text"
          name="nickname"
          placeholder="닉네임 (2~30자)"
          aria-label="닉네임"
          autoComplete="nickname"
          maxLength={MAX_LENGTH}
        />
        <button
          className="rounded bg-gray-700 p-3 text-white hover:bg-gray-800 disabled:opacity-50"
          type="submit"
          disabled={isSubmitting}
        >
          {isSubmitting ? "가입하는 중..." : "회원가입"}
        </button>
      </form>

      <p className="text-center text-sm text-gray-500">
        이미 계정이 있나요?{" "}
        <Link href={loginUrl(next)} className="underline">
          로그인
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
