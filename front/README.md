# 스프링부트와 Next.js 인증·인가 실습

[강의와 커밋 안내](https://www.slog.gg/p/14183) · [프론트엔드 기반 코드](https://github.com/jhs512/p-14175-3/tree/051) · [백엔드 기반 코드](https://github.com/jhs512/p-14181-2/tree/132)

Node.js 26.13.1과 pnpm 12.21.0을 사용합니다. 저장소 루트에서 터미널 두 개를 열고 각각 실행하세요.

**백엔드** · JDK 25가 필요합니다. Windows에서는 `gradlew.bat bootRun`을 실행하세요.

```sh
cd back
./gradlew bootRun
```

**프론트엔드**

```sh
cd front
pnpm install --frozen-lockfile
pnpm dev
```

[메인 페이지](http://localhost:3000)에서 시작합니다. 5강부터 API 서버는 `http://localhost:8080`을 사용합니다. 각 강의의 결과를 확인하려면 저장소 루트에서 `git switch --detach 005`처럼 태그를 선택하세요. 최신 코드로 돌아갈 때는 `git switch main`을 사용합니다.
