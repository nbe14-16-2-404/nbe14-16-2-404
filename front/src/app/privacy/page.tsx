import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "개인정보처리방침 | 어의없네",
};

const REPO_ISSUES_URL =
  "https://github.com/nbe14-16-2-404/nbe14-16-2-404/issues";

function Section({
  title,
  children,
}: {
  title: string;
  children: React.ReactNode;
}) {
  return (
    <section className="flex flex-col gap-2">
      <h2 className="font-bold">{title}</h2>
      <div className="flex flex-col gap-2 text-sm leading-relaxed text-gray-700">
        {children}
      </div>
    </section>
  );
}

// 개인정보처리방침 (1차 기획서 12. 개인정보 · 보안 고려사항)
// 수집 항목·쿠키·저장 위치를 바꾸면 이 페이지도 함께 고친다.
export default function Page() {
  return (
    <article className="flex flex-col gap-6 p-4">
      <div className="flex flex-col gap-1">
        <h1 className="text-xl font-bold">개인정보처리방침</h1>
        <p className="text-sm text-gray-500">시행일: 2026년 12월 21일</p>
      </div>

      <p className="text-sm leading-relaxed text-gray-700">
        &ldquo;어의없네&rdquo;(이하 &ldquo;서비스&rdquo;)는 교육 과정에서 만든
        끝말잇기 프로젝트입니다. 서비스는 게임과 단어장 제공에 꼭 필요한 정보만
        받으며, 이 방침에서 그 내용을 알려 드립니다.
      </p>

      <Section title="1. 수집하는 정보">
        <ul className="list-disc space-y-1 pl-5">
          <li>
            회원가입: 아이디, 비밀번호, 닉네임. 비밀번호는 원문을 저장하지 않고
            암호화한 값(BCrypt 해시)만 저장합니다.
          </li>
          <li>
            소셜 로그인을 쓰는 경우: 소셜 서비스가 주는 닉네임, 프로필 이미지
            주소, 회원 식별값만 저장합니다. 소셜 서비스가 이메일, 전화번호, 실명
            같은 정보를 함께 보내더라도 저장하지 않습니다.
          </li>
          <li>
            서비스 이용 기록: 대전 기록(낸 단어, 승패, 시각)과 단어장에 저장한
            단어.
          </li>
          <li>
            게스트: 이름이나 연락처 같은 개인정보는 받지 않습니다. 게스트 대전
            기록(낸 단어, 승패, 시각)은 임시 식별자와 함께 저장되며, 대전이 끝난
            뒤에도 남지만 전적·랭킹·단어장에는 쓰이지 않습니다.
          </li>
        </ul>
      </Section>

      <Section title="2. 이용 목적">
        <ul className="list-disc space-y-1 pl-5">
          <li>회원 확인과 로그인 유지</li>
          <li>대전 진행, 내 기록(전적)·단어장 제공</li>
          <li>
            랭킹 제공: 10판 이상 대전한 회원의 닉네임, 프로필 이미지, 승수,
            승률이 랭킹 화면에서 다른 이용자에게 보입니다.
          </li>
        </ul>
      </Section>

      <Section title="3. 보관 기간과 파기">
        <p>
          회원 정보와 이용 기록은 프로젝트를 운영하는 동안 보관하고, 프로젝트를
          마치면 데이터베이스와 함께 지체 없이 삭제합니다. 아직 화면에서 직접
          탈퇴하는 기능은 없으므로, 삭제를 원하시면 아래 문의처로 요청해 주세요.
        </p>
      </Section>

      <Section title="4. 쿠키">
        <p>
          서비스는 다음 쿠키만 사용합니다. 광고·분석용 쿠키는 쓰지 않습니다.
        </p>
        <ul className="list-disc space-y-1 pl-5">
          <li>
            <code>apiKey</code>, <code>accessToken</code>: 로그인 상태를
            유지합니다.
          </li>
          <li>
            <code>guestToken</code>: 게스트의 대전을 구분합니다.
          </li>
        </ul>
        <p>
          브라우저 설정에서 쿠키를 막을 수 있지만, 그러면 로그인과 대전을 이용할
          수 없습니다.
        </p>
      </Section>

      <Section title="5. 제3자 제공">
        <p>
          개인정보를 다른 곳에 제공하지 않습니다. 단어 뜻을 찾을 때 국립국어원
          표준국어대사전 Open API에 단어만 보내며, 이용자 정보는 보내지
          않습니다.
        </p>
      </Section>

      <Section title="6. 처리 위탁과 저장 위치">
        <p>서비스 운영을 위해 다음 클라우드 서비스를 이용합니다.</p>
        <ul className="list-disc space-y-1 pl-5">
          <li>Vercel: 화면(웹 페이지) 제공</li>
          <li>Render: 서버 운영</li>
          <li>
            Supabase: 데이터베이스. 데이터는 일본(도쿄) 지역에 저장됩니다.
          </li>
        </ul>
      </Section>

      <Section title="7. 이용자의 권리">
        <p>
          회원은 언제든지 자신의 정보를 확인하거나 고치거나 삭제해 달라고 요청할
          수 있습니다. 아래 문의처로 요청하시면 확인 후 처리합니다.
        </p>
      </Section>

      <Section title="8. 문의처">
        <p>
          개인정보와 관련한 문의는 프로젝트 저장소의{" "}
          <a
            href={REPO_ISSUES_URL}
            target="_blank"
            rel="noopener noreferrer"
            className="underline"
          >
            GitHub Issues
          </a>
          로 남겨 주세요.
        </p>
        <p>
          GitHub Issues는 누구나 볼 수 있는 공개 게시판입니다. 이슈에는 아이디,
          닉네임 같은 개인정보를 적지 말고 요청 내용만 남겨 주세요. 본인 확인에
          필요한 내용은 따로 안내합니다.
        </p>
      </Section>
    </article>
  );
}
