# 어의없네

> **"어의없게 지지 마세요"**
> 봇과 끝말잇기하면 단어장이 저절로 쌓이는 어휘 게임

프로그래머스 백엔드 데브코스 2차 팀 프로젝트 · 팀 **404** · 2026.12.17 ~ 2027.01.11

| 구분 | 배포 주소 |
|---|---|
| FE (Vercel) | https://nbe14-16-2-404.vercel.app |
| BE (Render) | https://eouieopne-back.onrender.com |

## 소개

"어이없네"를 "어의없네"로 쓰는 것처럼, 우리는 생각보다 단어 뜻을 정확히 모르고 지나칩니다.
그런데 **어의(語義)** 는 "단어의 뜻"이라는 진짜 단어입니다.

**어의없네**는 표준국어대사전으로 단어를 검증하는 **봇과 1:1 끝말잇기**를 하는 서비스입니다.
상대를 기다릴 필요 없이 짧은 틈에도 바로 한 판 할 수 있고,
게임에서 만난 단어는 뜻과 함께 단어장에 자동으로 쌓여 놀다 보면 어휘력이 늘어 있습니다.

### 차별점
- **대결 = 학습**: 대전에서 만난 단어가 단어장에 자동으로 저장됩니다.
- **대기 없는 대전**: 상대를 기다리지 않고 봇과 바로 시작합니다.
- **표준 사전 기반 검증**: 국립국어원 사전으로 검증해서 "이게 단어야?" 논쟁이 없습니다.

## 주요 기능 (MVP)

| 기능 | 설명 | 게스트 | 회원 |
|---|---|:---:|:---:|
| 단어 대전 | 봇과 끝말잇기 시작·기권, 단어 제출 → 규칙·사전 검증 → 봇 응답, 승패 판정 | ✅ | ✅ |
| 단어장 | 대전 단어 자동 저장, 조회·추가·삭제, 암기 상태 변경 | ❌ | ✅ |
| 전적 / 랭킹 | 내 전적·승률 조회, 전체 회원 랭킹 | ❌ | ✅ |

> 로그인 없이 **게스트**로 바로 플레이할 수 있습니다. 단, 게스트 게임은 전적·단어장에 저장되지 않고 랭킹에 반영되지 않습니다.
> 로그인: 아이디/비밀번호, 소셜 로그인 (카카오·구글·네이버)

### 끝말잇기 규칙
- 앞 단어의 끝 글자로 시작해야 합니다.
- 두 글자 이상의 **명사**만 인정합니다. (표준국어대사전 기준)
- 이미 나온 단어는 다시 쓸 수 없습니다.
- 단어를 잇지 못하거나 기권하면 패배합니다.

### 이번 범위에서 제외한 기능
실시간 사람 대전 · 단어 퀴즈 · 다국어 지원 · 모바일 앱 (반응형 웹으로 대체)

## 기술 스택

| 구분 | 기술 |
|---|---|
| Backend | Java 25, Spring Boot 4.2, Spring Security, JWT(jjwt), OAuth2 (카카오·구글·네이버), Spring Data JPA |
| Database | H2 (개발·테스트), PostgreSQL – Supabase (운영) |
| API 문서 | springdoc-openapi (Swagger UI) |
| Frontend | Next.js 16, React 19, TypeScript, Tailwind CSS 4, openapi-fetch |
| 외부 API | 국립국어원 표준국어대사전 Open API |
| Deploy | Render (BE), Vercel (FE), GitHub Actions (CI/CD) |

## 프로젝트 구조

```
.
├── back/    # Spring Boot API 서버 (localhost:8080)
├── front/   # Next.js 웹 클라이언트 (localhost:3000)
└── mcp/     # Claude로 게임을 만드는 로컬 MCP 서버 (mcp/README.md)
```

## 실행 방법

### 사전 준비
- JDK 25
- Node.js 26.13.1, pnpm 12.21.0 (`front/.node-version` 참고)

### 1. 환경 변수 파일 만들기 (최초 1회, 필수)

비밀값(JWT 키, 소셜 로그인 키)은 Git에 올리지 않고 `back/.env`에 따로 보관합니다.
`.env`가 없으면 **서버 실행과 테스트가 모두 실패**합니다.

```sh
cd back
cp .env.default .env
```

`back/.env`를 열어 `NEED_TO_SET` 값을 채웁니다.

- `CUSTOM__JWT__SECRET_KEY`: 충분히 긴 랜덤 문자열 (예: `openssl rand -hex 48`의 결과)
- `CUSTOM__DICTIONARY__API_KEY` (선택): 표준국어대사전 Open API 키. 비워 두면 가짜 사전(하드코딩한 단어 몇십 개)으로 동작합니다. 실제 사전으로 확인하려면 [Open API 안내](https://kdict.korean.go.kr/standard/openapi/openApiInfo.do)에서 키를 발급받아 넣습니다.
- `CUSTOM__PLAY__SECRET_ENCRYPTION_KEY` (선택): 게임 비밀키를 암호화하는 키 (`openssl rand -base64 32`의 결과). 비워 두면 게임 비밀키 등록만 503-2로 막힙니다. 자세한 내용은 [게임 제작 백엔드 설명](back/docs/play.md)을 참고하세요.
- 소셜 로그인 키: 팀 비공개 채널에서 공유받습니다. 비워 두면 아이디/비밀번호 로그인만 동작합니다. 자세한 내용은 [소셜 로그인 설정](#소셜-로그인-설정)을 참고하세요.

> ⚠️ `back/.env`는 절대 커밋하지 마세요. 이 리포는 Public입니다.
> `front/.env`는 공개돼도 되는 값(`NEXT_PUBLIC_*`)만 넣는 파일입니다. 비밀값을 넣지 마세요.

### 2. 백엔드 실행

```sh
cd back
./gradlew bootRun        # Windows: gradlew.bat bootRun
```

| 주소 | 설명 |
|---|---|
| http://localhost:8080/swagger-ui/index.html | Swagger API 문서 |
| http://localhost:8080/h2-console | H2 DB 콘솔 (JDBC URL: `jdbc:h2:./db_dev`, user: `sa`) |

개발 환경에서는 테스트 계정이 자동으로 생성됩니다. (`NotProdInitData`)

| 아이디 | 비밀번호 | 권한 |
|---|---|---|
| `admin` | `1234` | 관리자 |
| `user1` ~ `user3` | `1234` | 일반 회원 |

### 3. 프론트엔드 실행

```sh
cd front
pnpm install --frozen-lockfile
pnpm dev
```

http://localhost:3000 에서 확인합니다.

### 4. 테스트

```sh
cd back
./gradlew test
```

### API 타입 갱신 (백엔드 API를 바꾼 경우)

프론트의 API 타입(`front/src/global/backend/apiV1/schema.d.ts`)은 Swagger 문서에서 자동 생성합니다.
백엔드를 실행한 상태에서 아래 명령을 실행하세요. 이 파일은 직접 수정하지 않습니다.

```sh
cd front
pnpm dlx openapi-typescript http://localhost:8080/v3/api-docs \
  --properties-required-by-default \
  -o src/global/backend/apiV1/schema.d.ts
```

### 소셜 로그인 설정

카카오·구글·네이버 앱은 팀 공용으로 하나씩 등록해 두었습니다. 키를 공유받아 `back/.env`에 넣으면 로컬에서 바로 동작합니다.

**로그인이 안 될 때 (팀원)**

- 구글과 네이버 앱은 아직 테스트 상태라 **등록된 계정만** 로그인할 수 있습니다. 앱 관리자(회원·인증 담당)에게 본인 계정 등록을 요청하세요.
  - 구글: OAuth 동의 화면 → 테스트 사용자에 구글 계정 추가
  - 네이버: 멤버 관리에 네이버 아이디 추가
- `back/.env`의 키 값 앞뒤에 공백이나 따옴표가 없는지 확인하세요.

**콘솔에 등록된 설정 (앱 관리자)**

Redirect URI는 제공자마다 로컬용과 운영용을 모두 등록합니다. `{provider}`는 `kakao`, `google`, `naver`입니다.

| 환경 | Redirect URI |
|---|---|
| 로컬 | `http://localhost:8080/login/oauth2/code/{provider}` |
| 운영 | `https://nbe14-16-2-404.vercel.app/login/oauth2/code/{provider}` (프론트 주소. 프론트가 백엔드로 넘김) |

| 제공자 | 콘솔 | 필요한 설정 |
|---|---|---|
| 카카오 | [Kakao Developers](https://developers.kakao.com) | 카카오 로그인 활성화, 동의 항목은 닉네임·프로필 사진, Client Secret 발급 후 "사용함" |
| 구글 | [Google Cloud Console](https://console.cloud.google.com) | OAuth 동의 화면(외부), OAuth 클라이언트 ID(웹 애플리케이션) |
| 네이버 | [NAVER Developers](https://developers.naver.com) | 네이버 로그인(PC 웹), 제공 정보는 별명·프로필 사진 |

- 닉네임과 프로필 이미지만 받습니다. 이메일, 전화번호, 실명은 받지 않습니다.
- 운영은 콜백도 프론트를 거쳐야 로그인 쿠키가 프론트 주소에 붙습니다. `front/next.config.ts`의 rewrites가 `/api/*`, `/oauth2/*`, `/login/oauth2/*`를 백엔드로 넘깁니다.
- 프론트 주소가 바뀌면 세 콘솔의 Redirect URI와 아래 `OAUTH2_REDIRECT_BASE_URL`도 함께 바꿔야 합니다.

**운영 서버**

운영에서는 Render의 Secret File(`.env`)에 같은 키 6개와 `OAUTH2_REDIRECT_BASE_URL=https://nbe14-16-2-404.vercel.app`을 넣어야 소셜 로그인이 동작합니다.

- `OAUTH2_REDIRECT_BASE_URL`과 `FRONTEND_BASE_URL`은 끝에 `/`를 붙이지 않습니다. 붙이면 `//login/...`이 되어 콘솔 등록값과 달라집니다.
- `FRONTEND_BASE_URL`은 프론트 주소와 정확히 같아야 합니다. 프록시를 거쳐도 브라우저의 `Origin` 헤더가 그대로 넘어가 백엔드가 CORS 검사를 하기 때문입니다. 그래서 Vercel 미리보기 주소(`...-git-브랜치.vercel.app`)에서는 API 호출이 막힙니다.
- **Vercel 환경변수에 아래 두 값을 꼭 넣어야 합니다.** 저장소에 커밋된 `front/.env`에는 로컬 주소(`localhost`)가 들어 있어서, Vercel에 값이 없으면 빌드는 성공하지만 운영 프론트가 `localhost`를 부릅니다. Vercel 환경변수가 `front/.env`보다 우선합니다.
  - `NEXT_PUBLIC_API_BASE_URL=https://eouieopne-back.onrender.com` (프록시가 넘겨 줄 백엔드 주소)
  - `NEXT_PUBLIC_FRONTEND_BASE_URL=https://nbe14-16-2-404.vercel.app` (소셜 로그인 후 돌아올 주소)

## API 응답과 에러 코드

모든 API는 같은 형식(`RsData`)으로 응답합니다. 성공과 실패 모두 같아요.

```json
{ "resultCode": "409-2", "msg": "'사과'은(는) 이미 단어장에 있습니다.", "data": null }
```

- `resultCode`는 `HTTP 상태-번호` 형식이고, 응답의 HTTP 상태는 앞자리와 같습니다.
- 프론트는 분기할 때 `resultCode`를 보고, 사용자에게는 `msg`를 그대로 보여 줘도 됩니다.
- 새 코드를 만들면 이 표에 한 줄 추가해 주세요.

| resultCode | 뜻 | 대표 상황 |
| --- | --- | --- |
| 200-1 | 성공 | 조회, 수정, 삭제, 로그인 |
| 201-1 | 생성됨 | 가입, 대전 시작, 단어장 추가 |
| 400-1 | 입력값이 올바르지 않음 | 검증 실패(`필드-규칙-메시지` 형식, 여러 개면 줄바꿈), 본문 형식 오류, 타입 불일치, 필수 파라미터·헤더 누락, 소셜 아이디 형식으로 가입 |
| 400-2 | 끝말이 이어지지 않음 | 앞 단어의 끝 글자(두음법칙 포함)로 시작하지 않는 단어 |
| 400-3 | 이미 사용한 단어 | 이번 대전에서 나온 단어를 다시 냄 |
| 400-4 | 글자 수 부족 | 최소 글자 수보다 짧은 단어 |
| 400-5 | 쓸 수 없는 단어 | 한글 음절이 아님, 사전에 없거나 명사가 아님 |
| 400-6 | 이미 끝난 대전 | 끝난 대전에 단어 제출·항복 |
| 400-7 | 제한 시간 지남 | 턴 제한 시간(20초)과 여유 시간(2초)이 지난 뒤 단어 제출. 대전은 끝나지 않으며, 화면이 시간 초과 API로 패배 처리 |
| 400-9 | 스크립트 문법 오류 | 문법 오류가 있는 서버 스크립트로 게임 발행 |
| 401-1 | 로그인 필요 | 비로그인으로 회원 전용 API 호출, 없는 아이디, 비밀번호 불일치 |
| 401-2 | 인증 헤더 형식 오류 | `Authorization` 헤더가 `Bearer` 형식이 아님 |
| 401-3 | API 키 무효 | 로그아웃·다른 기기 로그인으로 무효가 된 키 (쿠키면 서버가 지움) |
| 403-1 | 권한 없음 | 관리자 전용 API, 컨트롤러·서비스에서 던진 권한 예외 |
| 403-2 | 본인 것이 아님 | 다른 사람의 대전, 다른 회원의 단어장 단어 |
| 403-3 | 게임 주인이 아님 | 다른 회원이 만든 게임의 초안 조회·저장·발행·비밀키 변경 |
| 403-4 | 비공개 처리된 게임 | 운영자가 비공개로 바꾼 게임을 발행 |
| 403-5 | 친구가 있는 방이 아님 | 같이 하기 입장권을 받을 때, 그 방에 지금 내 친구가 없음 (친구가 아니거나 이미 나감) |
| 403-6 | 자기 상품 구매 | 제작자가 자기 게임의 상품을 구매 |
| 404-1 | 데이터 없음 | 없는 id로 조회 |
| 404-2 | 경로 없음 | 없는 URL. 단 `/api/` 아래는 로그인하지 않으면 경로 확인 전에 401-1이 먼저 나감 |
| 405-1 | 지원하지 않는 메서드 | 경로는 있지만 HTTP 메서드가 다름 |
| 409-1 | 아이디 중복 | 이미 있는 아이디로 가입 (동시 가입 포함) |
| 409-2 | 단어장 중복 | 이미 단어장에 있는 단어를 추가 |
| 409-7 | 방이 꽉 참 | 같이 하기·비공개 방 입장권을 받을 때, 그 방의 인원이 다 참 |
| 409-8 | 삭제할 수 없는 게임 | 발행했거나 비공개 처리됐거나 상품이 있거나 테스트 플레이 중인 게임을 삭제 |
| 409-9 | 멱등성 키 재사용 | 다른 상품을 살 때 쓴 `Idempotency-Key`로 구매 |
| 409-10 | 이미 가진 상품 | 전에 산 상품을 다시 구매 |
| 4xx-1 | 그 밖의 요청 오류 | 지원하지 않는 Content-Type(415) 등. 앞자리는 실제 HTTP 상태 |
| 500-1 | 서버 오류 | 처리하지 못한 예외. 원인은 서버 로그에만 남김 |
| 503-1 | 사전 서비스 장애 | 표준국어대사전 Open API에 연결할 수 없거나 응답을 읽을 수 없음. 단어가 틀린 것이 아니므로 잠시 후 다시 시도 |
| 503-2 | 암호화 키 없음 | 서버에 `CUSTOM__PLAY__SECRET_ENCRYPTION_KEY`가 없어 게임 비밀키를 저장할 수 없음 |

## 협업 규칙

### 브랜치 전략

```
main  ← 발표·배포용. 마일스톤마다 dev에서 병합
 └ dev  ← 개발 통합 브랜치 (기본 브랜치, PR 대상)
    └ feature/#이슈번호-기능명   예) feature/#3-bot-game
```

- `main`, `dev`에는 직접 push할 수 없습니다. **반드시 PR**로 병합합니다.
- PR은 **팀원 1명 이상 승인** 후 병합합니다.

### 작업 흐름

```sh
git switch dev && git pull                 # 1. 최신 dev 받기
git switch -c feature/#3-bot-game          # 2. 기능 브랜치 만들기
# ... 작업 & 커밋 ...
git push -u origin feature/#3-bot-game     # 3. 원격에 올리기
# 4. GitHub에서 PR 생성 (base: dev) → 리뷰 승인 → Merge
```

### 커밋 메시지

`타입: 내용` 형식으로 작성합니다.

| 타입 | 용도 |
|---|---|
| `feat` | 새 기능 |
| `fix` | 버그 수정 |
| `refactor` | 동작 변경 없는 코드 개선 |
| `test` | 테스트 추가·수정 |
| `docs` | 문서 |
| `chore` | 빌드, 설정 등 기타 |

예) `feat: 봇 응답 단어 선택 로직 추가`

> Jira 티켓과 연결하려면 브랜치명·커밋 메시지·PR 제목 중 한 곳에 이슈 키(예: `WORD-1`)를 넣습니다.
> PR을 열면 티켓이 "진행 중"으로, 병합하면 "완료"로 자동 이동합니다.

## 참고

- 인증·인가 기반 코드: [강사님 스타터키트 (p-14184)](https://www.slog.gg/p/14184)
- [국립국어원 표준국어대사전 Open API](https://kdict.korean.go.kr/standard/openapi/openApiInfo.do)
