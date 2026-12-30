// 로그인한 뒤 돌아갈 주소(next) 검사. 실행: pnpm test
// 로그인 직후 이동할 곳을 정하는 보안 검사라, 다른 사이트로 보내는 값이 통과하면 안 된다.
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  joinUrl,
  loginUrl,
  toSafeNextPath,
  toSocialNextPath,
} from "../../src/global/auth/nextPath.ts";

const ALLOWED = [
  ["/", "/"],
  ["/play/3", "/play/3"],
  ["/play/3?room=a", "/play/3?room=a"],
  ["/play/3?room=1:v2:5", "/play/3?room=1:v2:5"],
  ["/play/3?draft=1", "/play/3?draft=1"],
  ["/game-apps/2#top", "/game-apps/2#top"],
  // "."과 ".."은 정리한 경로로 돌려준다. 사이트 밖으로 나가지 않으면 받는다.
  ["/./play/3", "/play/3"],
  ["/game-apps/../play/3", "/play/3"],
];

const REJECTED = [
  ["비어 있음", ""],
  ["null", null],
  ["undefined", undefined],
  ["전체 주소", "https://evil.com"],
  ["전체 주소 (http)", "http://evil.com/play/3"],
  ["프로토콜 없는 다른 사이트", "//evil.com"],
  ["역슬래시", "/\\evil.com"],
  ["역슬래시가 중간에", "/play/3\\..\\evil.com"],
  ["탭이 든 값", "/\t/evil.com"],
  ["줄바꿈이 든 값", "/\n/evil.com"],
  ["끝의 줄바꿈", "/play/3\n"],
  ["/로 시작하지 않음", "play/3"],
  ["javascript:", "javascript:alert(1)"],
  // 글자 모양은 "/"로 시작하지만, 정리하면 "//evil.com"이 되는 값들
  ["./ 뒤의 //", "/.//evil.com"],
  ["../ 뒤의 //", "/..//evil.com"],
  ["경로 뒤 ../ 뒤의 //", "/play/..//evil.com"],
  ["여러 번 올라감", "/play/3/../..//evil.com"],
  ["%2e로 쓴 ..", "/%2e%2e//evil.com"],
  ["%2E로 쓴 .", "/%2E//evil.com"],
];

for (const [raw, expected] of ALLOWED) {
  test(`받음: ${raw}`, () => {
    assert.equal(toSafeNextPath(raw), expected);
  });
}

for (const [name, raw] of REJECTED) {
  test(`거절: ${name}`, () => {
    assert.equal(toSafeNextPath(raw), null);
  });
}

test("받은 값은 다시 주소로 읽어도 같은 사이트다", () => {
  for (const [raw] of ALLOWED) {
    const url = new URL(toSafeNextPath(raw), "https://example.test");
    assert.equal(url.origin, "https://example.test", raw);
  }
});

test("loginUrl·joinUrl: next를 주소에 실어 보낸다", () => {
  assert.equal(loginUrl("/play/3"), "/members/login?next=%2Fplay%2F3");
  assert.equal(joinUrl("/play/3"), "/members/join?next=%2Fplay%2F3");
  assert.equal(
    loginUrl("/play/3?room=a"),
    "/members/login?next=%2Fplay%2F3%3Froom%3Da",
  );
});

test("loginUrl: 충전 성공 화면의 결제 정보가 로그인 뒤에도 그대로 남는다", () => {
  const next =
    "/wallet/charge/success?paymentKey=tgen_a%2Bb&orderId=o-1&amount=1000";
  const params = new URL(loginUrl(next), "http://localhost").searchParams;

  assert.equal(toSafeNextPath(params.get("next")), next);
});

test("loginUrl·joinUrl: next가 없거나 받을 수 없으면 붙이지 않는다", () => {
  assert.equal(loginUrl(), "/members/login");
  assert.equal(loginUrl(null), "/members/login");
  assert.equal(loginUrl("//evil.com"), "/members/login");
  assert.equal(loginUrl("/play/..//evil.com"), "/members/login");
  assert.equal(joinUrl("https://evil.com"), "/members/join");
});

test("toSocialNextPath: 플레이 화면 주소(/play/숫자)만 받는다", () => {
  assert.equal(toSocialNextPath("/play/3"), "/play/3");
  assert.equal(toSocialNextPath("/play/1234567890"), "/play/1234567890");

  for (const next of [
    null,
    "/",
    "/wallet",
    "/play/",
    "/play/abc",
    "/play/3/",
    "/play/3?room=a",
    "/play/3?draft=1",
    "/play/3/../../members/me",
  ]) {
    assert.equal(toSocialNextPath(next), null, String(next));
  }
});
