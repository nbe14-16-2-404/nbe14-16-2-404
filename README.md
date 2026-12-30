<!-- 보는 사람의 GitHub 테마가 어두우면 source, 아니면 img가 보인다 -->
<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="mascot/brand/logo/logo-meaning-dark.png">
    <img src="mascot/brand/logo/logo-meaning.png" alt="어의없네 - 어의(語義): 말의 뜻" width="520">
  </picture>
</h1>

<p align="center">
  <b>"어의없게 지지 마세요"</b><br>
  끝말잇기로 시작해, 직접 만든 게임을 함께 즐기는 게임 플랫폼
</p>

<p align="center">
  <a href="https://nbe14-16-2-404.vercel.app"><img src="https://img.shields.io/badge/%EC%A7%80%EA%B8%88%20%ED%94%8C%EB%A0%88%EC%9D%B4%ED%95%98%EA%B8%B0-C02026?style=for-the-badge&logo=vercel&logoColor=white" alt="지금 플레이하기"></a><br>
  <sub>쉬고 있던 서버가 깨어나느라 첫 접속은 1~2분 걸릴 수 있어요</sub>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java%2025-437291?style=flat-square&logo=openjdk&logoColor=white" alt="Java 25">
  <img src="https://img.shields.io/badge/Spring%20Boot%204.2-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot 4.2">
  <img src="https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL">
  <img src="https://img.shields.io/badge/Next.js%2016-000000?style=flat-square&logo=nextdotjs&logoColor=white" alt="Next.js 16">
  <img src="https://img.shields.io/badge/React%2019-20232A?style=flat-square&logo=react&logoColor=61DAFB" alt="React 19">
  <img src="https://img.shields.io/badge/Three.js-000000?style=flat-square&logo=threedotjs&logoColor=white" alt="Three.js">
</p>

<p align="center">
  <a href="https://github.com/nbe14-16-2-404/nbe14-16-2-404/actions/workflows/ci-back.yml"><img src="https://github.com/nbe14-16-2-404/nbe14-16-2-404/actions/workflows/ci-back.yml/badge.svg" alt="백엔드 CI"></a>
  <a href="https://github.com/nbe14-16-2-404/nbe14-16-2-404/actions/workflows/ci-front.yml"><img src="https://github.com/nbe14-16-2-404/nbe14-16-2-404/actions/workflows/ci-front.yml/badge.svg" alt="프론트엔드 CI"></a>
</p>

<p align="center">
  프로그래머스 백엔드 데브코스 14기 16회차 2차 팀 프로젝트 · 팀 <b>404</b> · 2026.12.17 ~ 2027.01.11
</p>

## 소개

"어이없네"를 "어의없네"로 쓰는 것처럼, 우리는 생각보다 단어 뜻을 정확히 모르고 지나칩니다.
그런데 **어의(語義)** 는 "말의 뜻"이라는 진짜 단어입니다.

**어의없네**는 표준국어대사전으로 단어를 검증하는 **봇과의 1:1 끝말잇기**에서 출발했습니다.
지금은 회원이 브라우저에서 **게임을 직접 만들어 발행하고**, 다른 회원과 **실시간으로 함께 플레이하는** 플랫폼입니다.

### 할 수 있는 것
- **플레이**: 봇과 끝말잇기를 하거나, 다른 회원이 만든 게임에 들어가 함께 놉니다.
- **제작**: 설치 없이 웹 에디터에서 맵을 꾸미고 JavaScript로 규칙을 짜서 발행합니다.
- **학습**: 게임에서 만난 단어를 뜻과 함께 단어장에 저장합니다. 직접 만든 게임에서도 단어장, 두음법칙, 초성 기능을 쓸 수 있습니다.

## 주요 기능

### 게임 플랫폼

| 기능 | 설명 | 게스트 | 회원 |
|---|---|:---:|:---:|
| 게임 둘러보기 | 공개 게임 목록·상세, 이름 검색, 지금 플레이 중인 인원 | ✅ | ✅ |
| 게임 플레이 | 웹소켓 방에서 실시간 멀티플레이, 빈자리가 있는 방에 자동 배정, 방 코드로 들어가는 비공개 방 | ❌ | ✅ |
| 게임 제작 | 2D/3D 맵 편집, 서버 스크립트, 템플릿, 테스트 플레이, 발행과 버전 관리, 공개 내리기 | ❌ | ✅ |
| 친구 / DM | 친구 요청·수락, 온라인 표시, 친구와 실시간 1:1 DM, 친구가 있는 방으로 같이 하기 | ❌ | ✅ |
| 상점 / 지갑 | 어의코인으로 상품 구매, 인벤토리, 거래 내역. 제작자는 자기 게임에 상품 등록 | ❌ | ✅ |

> 어의코인은 운영자가 지급합니다. 실제 돈으로 충전하거나 정산하는 기능은 없습니다.

### 끝말잇기와 단어장

| 기능 | 설명 | 게스트 | 회원 |
|---|---|:---:|:---:|
| 봇 대전 | 난이도 선택, 단어 제출 → 규칙·사전 검증 → 봇 응답, 승패 판정 | ✅ | ✅ |
| 단어장 | 대전에서 만난 단어를 골라 저장, 검색해서 직접 추가, 암기 상태 변경 | ❌ | ✅ |
| 전적 / 랭킹 | 내 전적·승률 조회, 전체 회원 랭킹 | ❌ | ✅ |

> 게스트 대전은 전적과 랭킹에 반영되지 않습니다.
> 로그인: 아이디/비밀번호, 소셜 로그인 (카카오·구글·네이버)

**끝말잇기 규칙**
- 앞 단어의 끝 글자로 시작해야 합니다. 두음법칙도 인정합니다. (예: 력 → 역)
- 두 글자 이상의 **명사**만 인정합니다. (표준국어대사전 기준)
- 이미 나온 단어는 다시 쓸 수 없습니다.
- 20초 안에 단어를 잇지 못하거나 기권하면 패배합니다.

## 게임이 만들어지는 과정

```mermaid
flowchart LR
    A["템플릿·빈 맵"] --> B["맵 편집·<br/>스크립트 작성"]
    B --> C["테스트 플레이"]
    C --> D["발행"]
    D --> E["다른 회원이<br/>플레이"]
    E -. "오류 확인 후 수정" .-> B
```

- **초안과 발행본을 나눕니다.** 만드는 중인 내용은 발행하기 전까지 플레이어에게 보이지 않습니다.
- **스크립트는 서버의 샌드박스(GraalJS)에서 실행합니다.** 실행량과 메모리를 제한합니다.
- **게임 데이터를 저장할 수 있습니다.** 스크립트의 `datastore`로 최고 기록 같은 값을 남깁니다.

설계 이유와 코드 읽는 순서는 [게임 제작 백엔드 설명](back/docs/play.md)에 있습니다.

## 기술 스택

| 구분 | 기술 | 쓰임 |
|---|---|---|
| **Backend** | ![Java 25](https://img.shields.io/badge/Java%2025-437291?style=flat-square&logo=openjdk&logoColor=white) ![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot%204.2-6DB33F?style=flat-square&logo=springboot&logoColor=white) ![Spring Security](https://img.shields.io/badge/Spring%20Security-6DB33F?style=flat-square&logo=springsecurity&logoColor=white) ![Spring Data JPA](https://img.shields.io/badge/Spring%20Data%20JPA-6DB33F?style=flat-square&logo=spring&logoColor=white) | 로그인은 JWT(jjwt), OAuth2 (카카오·구글·네이버) |
| **실시간** | ![WebSocket](https://img.shields.io/badge/WebSocket-010101?style=flat-square) ![STOMP](https://img.shields.io/badge/STOMP-555555?style=flat-square) | WebSocket은 게임 방, STOMP는 친구 온라인 표시·DM |
| **스크립트 실행** | ![GraalJS](https://img.shields.io/badge/GraalJS-F29111?style=flat-square) | 회원이 만든 스크립트를 GraalVM Polyglot 샌드박스에서 실행 |
| **Database** | ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white) ![Supabase](https://img.shields.io/badge/Supabase-3FCF8E?style=flat-square&logo=supabase&logoColor=white) ![H2](https://img.shields.io/badge/H2-09476B?style=flat-square) | 운영은 PostgreSQL(Supabase), 개발·테스트는 H2 |
| **Frontend** | ![Next.js 16](https://img.shields.io/badge/Next.js%2016-000000?style=flat-square&logo=nextdotjs&logoColor=white) ![React 19](https://img.shields.io/badge/React%2019-20232A?style=flat-square&logo=react&logoColor=61DAFB) ![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white) ![Tailwind CSS 4](https://img.shields.io/badge/Tailwind%20CSS%204-06B6D4?style=flat-square&logo=tailwindcss&logoColor=white) | API 호출은 openapi-fetch |
| **게임 화면·에디터** | ![Three.js](https://img.shields.io/badge/Three.js-000000?style=flat-square&logo=threedotjs&logoColor=white) ![Monaco Editor](https://img.shields.io/badge/Monaco%20Editor-0065A9?style=flat-square) | 2D/3D 게임 화면, 스크립트 편집기 |
| **API 문서** | ![Swagger UI](https://img.shields.io/badge/Swagger%20UI-85EA2D?style=flat-square&logo=swagger&logoColor=black) | springdoc-openapi |
| **Deploy** | ![Render](https://img.shields.io/badge/Render-000000?style=flat-square&logo=render&logoColor=white) ![Vercel](https://img.shields.io/badge/Vercel-000000?style=flat-square&logo=vercel&logoColor=white) ![GitHub Actions](https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white) | Render(BE), Vercel(FE), GitHub Actions(CI/CD) |
| **외부 API** | ![표준국어대사전](https://img.shields.io/badge/표준국어대사전-C02026?style=flat-square) | 국립국어원 Open API |

## 시스템 구성도

```mermaid
flowchart TB
    User["브라우저"]

    subgraph Vercel
        FE["Next.js<br/>화면·게임 에디터"]
    end

    subgraph Render["Render (Singapore)"]
        API["Spring Boot<br/>REST API·로그인"]
        RT["실시간 서버<br/>게임 방·온라인 표시·DM"]
        JS["GraalJS 샌드박스<br/>회원 스크립트 실행"]
    end

    DB[("PostgreSQL<br/>Supabase")]
    Dict["표준국어대사전<br/>Open API"]
    Social["소셜 로그인<br/>카카오·구글·네이버"]
    Ext["제작자가 허용한<br/>외부 API"]

    User -- "HTTPS" --> FE
    FE -- "API 요청 전달 (rewrites)" --> API
    User -- "WebSocket·STOMP (일회용 입장권)" --> RT
    RT <--> JS
    API --> DB
    RT --> DB
    API --> Dict
    API --> Social
    JS --> Ext
```

- **API 요청은 프론트를 거칩니다.** 로그인 쿠키가 `SameSite=Strict`라서, 브라우저에 같은 사이트로 보이도록 Next.js가 백엔드로 넘깁니다.
- **웹소켓은 백엔드에 바로 연결합니다.** 이때는 쿠키 대신 API로 미리 받은 일회용 입장권으로 회원을 확인합니다.
- REST API, 실시간 서버, 샌드박스는 **하나의 Spring Boot 앱** 안에서 함께 실행됩니다.

### 배포 주소

| 구분 | 배포 주소 |
|---|---|
| 🎮 서비스 (Vercel) | https://nbe14-16-2-404.vercel.app |
| ⚙️ API 서버 (Render) | https://eouieopne-back.onrender.com |

## 프로젝트 구조

```
.
├── .github/workflows/         # CI(백·프론트)와 백엔드 배포
├── back/                      # Spring Boot API 서버 (localhost:8080)
│   ├── docs/play.md           # 게임 제작 백엔드 설명
│   ├── src/test/              # 백엔드 테스트
│   └── src/main/
│       ├── java/com/back/
│       │   ├── domain/        # 기능별 코드
│       │   │   ├── game/      # 봇과 끝말잇기 대전
│       │   │   ├── word/      # 사전 검증, 단어 검색
│       │   │   ├── vocabulary/  # 단어장
│       │   │   ├── play/      # 게임 플랫폼
│       │   │   │   ├── game/        # 게임 만들기·저장·발행, 템플릿
│       │   │   │   ├── room/        # 실시간 방 서버 (웹소켓)
│       │   │   │   ├── script/      # 회원 스크립트 샌드박스
│       │   │   │   ├── datastore/   # 게임별 저장값
│       │   │   │   ├── http/, secret/            # 외부 호출 관문, 비밀키 암호화
│       │   │   │   ├── playcount/, scripterror/  # 플레이 횟수, 스크립트 오류 모음
│       │   │   │   └── vocabulary/  # 게임에서 단어장에 저장
│       │   │   ├── shop/, wallet/          # 상품·구매, 어의코인
│       │   │   ├── friend/, dm/, presence/ # 친구, DM, 온라인 표시
│       │   │   └── member/, home/          # 회원·전적·랭킹, 서버 첫 화면
│       │   ├── global/        # 보안, 예외 처리, 공통 응답
│       │   └── standard/      # 공용 유틸
│       └── resources/play/    # 게임 템플릿, 스크립트 런타임
├── front/                     # Next.js 웹 클라이언트 (localhost:3000)
│   ├── public/studio/         # 게임 에디터
│   ├── src/
│   │   ├── app/               # 화면 (주소별 페이지)
│   │   ├── domain/            # 기능별 컴포넌트와 API 호출
│   │   └── global/            # 로그인 상태, API 클라이언트
│   └── tests/
├── research/                  # 조사 자료
└── roblox-clone-demo/         # 게임 플랫폼의 바탕이 된 초기 데모
```

기능 폴더는 대부분 `controller → service → repository → entity`로 역할을 나누고, 요청·응답 모양은 `dto`에 둡니다.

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
- `CUSTOM__PAYMENT__TOSS__SECRET_KEY` (선택): 토스페이먼츠 시크릿 키. 비워 두면 코인 충전만 503-3으로 막힙니다. 자세한 내용은 [코인 충전 설정](#코인-충전-설정)을 참고하세요.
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

백엔드와 프론트엔드를 각각 실행합니다. 두 명령 모두 저장소 루트에서 시작합니다.

```sh
cd back
./gradlew test           # Windows: gradlew.bat test
```

```sh
cd front
pnpm test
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

### 코인 충전 설정

토스페이먼츠 **테스트 키**로 결제합니다. 실제로 돈이 나가지 않습니다. 키가 없어도 다른 기능은 모두 동작합니다.

[토스페이먼츠 개발자센터](https://developers.tosspayments.com)의 API 키 메뉴에서 **API 개별 연동 키** 한 쌍을 복사해 넣고, 백엔드와 프론트를 다시 시작합니다.

| 키 | 로컬 | 운영 |
|---|---|---|
| 클라이언트 키 (`test_ck_...`) | `front/.env.local`의 `NEXT_PUBLIC_TOSS_CLIENT_KEY` | Vercel 환경변수 |
| 시크릿 키 (`test_sk_...`) | `back/.env`의 `CUSTOM__PAYMENT__TOSS__SECRET_KEY` | Render Secret File(`.env`) |

- 결제위젯 연동 키(`test_gck_...`, `test_gsk_...`)로는 결제창을 띄울 수 없습니다.
- 두 키는 같은 상점의 한 쌍이어야 합니다.
- 클라이언트 키는 커밋되는 `front/.env`가 아니라 `front/.env.local`에 넣습니다. 시크릿 키는 프론트에 넣지 않습니다.
- `NEXT_PUBLIC_*` 값은 빌드할 때 코드에 들어갑니다. Vercel에서 값을 바꾸면 다시 배포해야 합니다.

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
- 코인 충전에 필요한 키는 [코인 충전 설정](#코인-충전-설정)을 참고하세요. 없으면 충전만 막힙니다.

## 참고

- 인증·인가 기반 코드: [강사님 스타터키트 (p-14184)](https://www.slog.gg/p/14184)
- [국립국어원 표준국어대사전 Open API](https://kdict.korean.go.kr/standard/openapi/openApiInfo.do)
