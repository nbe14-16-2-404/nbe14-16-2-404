# 게임 제작 백엔드 (`com.back.domain.play`)

회원이 게임을 만들고 발행하는 백엔드입니다. 데모(`roblox-clone-demo/`)의 파일 저장을 DB로 바꾸고, 로그인과 게임 주인 권한을 붙였습니다. (2차 기획서 v2)

- 주소는 `/api/v1/game-apps`입니다. v1 대전(`/api/v1/games`)과는 다른 기능입니다.
- 개발 환경에서는 샘플 게임 3개가 admin의 게임으로 들어갑니다. (`PlayDevInitData`)
- 새 에러 코드(400-9, 403-3, 403-4, 503-2)는 루트 README의 표에 있습니다.

## 설정

비밀키 기능을 쓰려면 `CUSTOM__PLAY__SECRET_ENCRYPTION_KEY`가 필요합니다. 로컬은 `back/.env`, 운영은 Render의 Secret File(`.env`)에 넣습니다.
`openssl rand -base64 32`로 만들고, 로컬과 운영은 서로 다른 값을 씁니다. 값을 바꾸면 이미 저장된 비밀키는 읽을 수 없습니다.

## 읽는 순서

경로는 `back/src/main/java/com/back/domain/play/` 기준입니다. `resources/`는 `back/src/main/resources/`입니다.

| 순서 | 파일 | 볼 것 |
|---|---|---|
| 1 | `game/entity/GameApp`, `GameVersion` | 게임과 버전. 버전 0 = 초안, 1부터 = 발행본 |
| 2 | `game/service/GameAppService` | 만들기 → 저장 → 발행 |
| 3 | `game/controller/ApiV1GameAppController` | 주소와 입력 검증 |
| 4 | `datastore/DataStore` → `DataStoreService` | 스크립트의 `datastore.get/set`이 DB에 남기까지 |
| 5 | `secret/SecretCipher` → `GameSecretService` | 비밀키 암호화 |
| 6 | `script/ServerScript`, `resources/play/script/runtime.js` | 회원 스크립트 샌드박스 (데모 그대로) |
| 7 | `http/HttpGateway` | 스크립트의 외부 호출 관문 |

## 왜 이렇게 했나

**초안과 발행본을 나눴다.** 저장은 초안만 바꾸고, 발행은 초안을 새 버전으로 복사합니다. 만드는 중인 맵이 플레이어에게 보이지 않습니다.
제목·설명·허용 도메인도 버전마다 따로 둡니다. 발행한 게임의 제목을 고쳐도 다시 발행하기 전에는 공개 목록에 옛 제목이 나옵니다.
저장과 발행은 게임 행을 잠그고(비관적 락) 하나씩 처리합니다. 동시에 발행해도 버전 번호가 겹치지 않습니다.

**스크립트는 주인에게만 보인다.** 데모의 게임 조회는 `server.js`까지 모두에게 돌려줬습니다. 여기서는 공개 상세에 넣지 않고, 주인 전용 초안 API에서만 줍니다.

**비공개는 지우지 않고 상태만 바꾼다.** 운영자가 `/adm/games` 화면에서 비공개로 바꾸면 목록·상세·새 입장에서 빠지고 다시 발행할 수 없습니다. 비공개를 풀면 마지막 공개 버전이 그대로 돌아옵니다. 발행한 적이 없는 게임은 비공개로 바꿀 수 없습니다(400-1).
이미 열린 방도 닫힙니다. 비공개가 DB에 저장된 뒤 `GameHiddenEvent`를 받아 `RoomManager.closeRooms`가 처리합니다. 접속은 바로 끊고, 스크립트의 `onLeave`는 마저 실행해 저장할 기회를 줍니다.
스크립트가 방을 붙잡고 있으면 3초 뒤에 밖에서 멈춥니다. 그래도 안 멈추면(도는 중에 멈출 수 없는 계산) 오류 로그를 남기며, 그때는 서버를 다시 시작해야 합니다.

**한 사람이 느려도 방은 기다리지 않는다.** 사람마다 메시지함(`Outbox`)을 두고 따로 보냅니다. 방 루프가 직접 보내면, 데이터를 받지 않는 한 사람(화면이 꺼진 휴대폰 등) 때문에 그 방의 모두가 멈춥니다. 512K자 넘게 밀리면 연결을 끊습니다.

**DataStore는 메모리에서 읽고, 뒤에서 DB에 쓴다.** 방 루프는 초당 20번 돕니다. 그 안에서 DB를 기다리면 방 전체가 멈춥니다.
그래서 방을 열 때 한 번에 읽고, `set`은 메모리만 바꾼 뒤 다른 스레드가 바뀐 키만 저장합니다.
대신 서버가 갑자기 죽으면 마지막 변경은 사라질 수 있습니다. 정상 종료와 재배포 때는 저장하고 내려갑니다.
방을 닫을 때 저장에 실패하면 메모리에 남겨 두었다가, 그 게임이 다시 닫히거나 서버가 내려갈 때 다시 저장합니다.
한 게임에 방이 여러 개 열리면, 같은 게임의 방끼리 DataStore 하나를 함께 씁니다. `get`과 `set`을 따로 잠그므로, 여러 방의 스크립트가 같은 키를 읽고 고쳐 쓰면 마지막에 쓴 값이 남고 그 사이에 다른 방이 쓴 값은 사라질 수 있습니다.

**비밀키는 암호문만 저장한다.** AES-256-GCM을 쓰고, 게임 id와 이름을 함께 인증합니다. 다른 게임의 암호문을 복사해 와도 풀리지 않습니다.
암호화 키가 없으면 평문으로 저장하지 않고 503-2로 막습니다.

**두음법칙은 v1과 같은 코드를 쓴다.** `korean.canFollow`와 `korean.allowedFirstChars`는 `HostApi`를 거쳐 v1의 `DueumRule`을 부릅니다. JS로 다시 짜면 규칙이 두 벌이 되어 서로 달라질 수 있습니다.
Java 쪽 계산은 실행 문장 수 제한에 걸리지 않으므로, `runtime.js`에서 글자 수를 100자로 막습니다.

**외부 호출은 검사한 IP로만 연결한다.** 도메인을 한 번 조회해 검사하고 연결할 때 또 조회하면, 그 사이에 DNS 답을 내부망 주소로 바꿔치기할 수 있습니다(DNS 리바인딩).
그래서 연결할 때 쓰는 조회(`PublicOnlyResolver`) 안에서 검사합니다. JDK `HttpClient`는 조회를 바꿔 끼울 수 없어 Apache HttpClient 5를 씁니다.

**템플릿은 파일이 원본이다.** 새 게임을 만들 때 `template`을 보내면 `resources/play/samples/`의 맵·스크립트·허용 도메인을 복사합니다. (`game/sample/GameSampleService`)
운영 DB에는 샘플 게임이 없으므로 DB의 게임을 원본으로 삼지 않습니다. 비밀키는 복사하지 않습니다.
템플릿을 추가하려면 `{이름}.json`을 넣고 `GameSampleService.TEMPLATES`에 이름을 적습니다. 화면 목록은 `GET /api/v1/game-apps/templates`를 읽어 저절로 늘어납니다.

**공식 게임은 운영자가 만든 게임이다.** 따로 저장하지 않고 게임 주인의 역할로 판단합니다(`GameApp.isOfficial`). 응답의 `official`로 알려 줍니다.

**단어장 저장 실패는 예외가 아니라 결과로 알린다.** `await player.saveToVocabulary(단어)`는 `{ ok, reason }`을 돌려줍니다. 게스트는 흔한데, 예외로 알리면 그 뒤의 점수 올리기 같은 코드까지 멈춥니다. 빈 문자열이나 `undefined`처럼 잘못된 단어도 결과로 알립니다. 이미 단어장에 있는 단어는 성공입니다.
사전 조회와 DB 저장은 다른 스레드에서 하고(`vocabulary/PlayVocabularyService`), 게임당 분당 60회로 제한합니다. 방마다 결과를 기다리는 저장은 20개까지이고, 넘으면 바로 실패로 알립니다.
게임마다 한 번에 하나씩 차례로 저장하므로, 사전이 느려도 한 게임이 다른 게임의 저장을 막지 못합니다.
사전 API는 DB에 없는 단어만 부릅니다. 사전에 없던 단어는 1시간 기억하고, 모든 게임을 합쳐 하루 5,000번(`custom.dictionary.playCallsPerDay`)까지 부릅니다. 같은 키를 쓰는 끝말잇기 대전의 몫을 남기기 위해서입니다. 횟수는 메모리에서 세므로 서버를 다시 시작하면 0부터 셉니다.
서버를 내릴 때는 밀린 저장을 10초까지만 기다립니다.
`onLeave`에서도 저장할 수 있습니다. 다만 마지막 사람이 나가면 방이 닫혀 `await` 뒤의 코드가 실행되지 않으므로, 여러 단어는 `await` 없이 한 번에 부릅니다.

**스크립트는 결제할 수 없다.** `market.prompt(player, 상품코드)`는 플랫폼의 구매 확인 창을 띄워 달라는 요청일 뿐입니다. 스크립트가 사용자 몰래 코인을 쓰지 못하게, 결제하는 API는 만들지 않았습니다.
한 플레이어에게는 3초에 한 번만 창을 띄웁니다. 스크립트가 시계(`Date.now`)를 바꿔 피할 수 없게 Java(`HostApi`)에서 셉니다.
흐름은 `market.prompt` → 확인 창 → 사용자가 누름 → 구매 API → 방에 알림 → `players.onPurchase`입니다. 확인 창과 구매 API는 아직 없습니다.
상품은 한 번 사면 계속 가지는 이용권뿐입니다. 부활권처럼 여러 번 사는 소모성 상품은 팔 수 없습니다.
구매 직후 나간 플레이어는 `onPurchase`를 못 받습니다. 그래서 효과는 `onPurchase`에서 한 번 주지 말고, 필요할 때마다 `player.owns`로 확인하는 편이 안전합니다. `resources/play/samples/fade-obby.server.js`(체크포인트 이용권)가 예시입니다.

## 기획서와 다른 점

| 기획서 | 여기 | 이유 |
|---|---|---|
| `datastore_entry`: 게임+키 유일 | 게임+`scope`+키 유일 | 테스트 플레이가 실제 기록을 덮지 않게 나눴다 (데모도 나눠 뒀음) |
| — | `GET /api/v1/game-apps/mine` | 발행 전 게임을 다시 찾아 편집하려면 필요하다 |
| — | 스크립트의 `market.hasProduct(code)` | `market.prompt`는 등록되지 않은 상품이면 오류를 낸다. 상품을 등록하기 전에도 게임이 돌아가게 하려면 먼저 물어볼 수 있어야 한다 |

## 에디터 화면

에디터는 React가 아니라 정적 파일입니다. `front/public/studio/`에 있고, 주소는 `/studio/editor.html?game=게임번호`입니다.
내 게임 목록과 새 게임 만들기(`/studio`)는 Next.js 화면입니다. (`front/src/app/studio/page.tsx`)

| 순서 | 파일 (`front/public/studio/`) | 볼 것 |
|---|---|---|
| 1 | `editor.html` | 화면 틀. Three.js는 `lib/`에서 받는다(아래 설명) |
| 2 | `api.js` | 백엔드 호출. 응답(`RsData`)을 벗겨 `data` 또는 `error`로 돌려준다 |
| 3 | `editor.js` | 초안 불러오기 → 편집 → 저장·발행 |
| 4 | `engine.js` | 블록을 그리고 충돌을 계산하는 부분. 플레이 화면도 이 파일을 쓴다 |
| 5 | `code-editor.js`, `script-api.d.ts` | 코드 편집기(Monaco)와 자동완성에 쓰는 스크립트 API 설명 |

**로그인 토큰을 직접 다루지 않는다.** 에디터가 프론트와 같은 주소에서 열리고, `/api/*`는 `front/next.config.ts`의 rewrites가 백엔드로 넘깁니다. 그래서 쿠키가 저절로 함께 갑니다.

**외부 라이브러리는 CDN이 아니라 우리 주소에서 준다.** 로그인 쿠키와 비밀키를 다루는 페이지이기 때문입니다. `three`와 `monaco-editor`를 npm 패키지로 받아 두고, `pnpm dev`·`pnpm build`가 먼저 `front/scripts/copy-studio-libs.mjs`를 돌려 `public/studio/lib/`로 복사합니다(커밋하지 않는 폴더). three의 다른 파일이 더 필요하면 그 스크립트의 목록에 추가합니다.

**주인 확인은 서버가 한다.** 에디터는 초안을 불러올 때 401-1(로그인 필요)이나 403-3(주인 아님)을 받으면 안내만 보여 줍니다.

`runtime.js`의 스크립트 API를 바꾸면 `script-api.d.ts`도 함께 바꿔야 합니다.

## 스크립트 메모리·시간 제한

무료판 GraalJS는 스크립트별 메모리 상한을 걸 수 없고, 실행 문장 수 제한은 내장 함수 하나가 오래 도는 것을 세지 못합니다. 그래서 `script/ScriptMemoryGuard`가 20ms마다 지켜보고, 넘으면 **그 스크립트만** 멈춥니다. 방은 계속 돕니다.

| 막는 것 | 방법 |
|---|---|
| 한 번에 많이 쓰기 | 이벤트 하나에서 새로 쓴 메모리가 64MB를 넘으면 멈춘다 |
| 한 문장으로 힙보다 크게 쓰기 | 메모리 부족 오류가 그 스크립트에서 난다. 바로 닫고 메모리를 돌려받는다 |
| 조금씩 계속 쌓기 | 정리(GC)한 뒤에도 힙이 85% 넘게 차 있으면, 메모리를 가장 빨리 쓰는 스크립트부터 멈춘다 |
| 내장 함수로 오래 돌기 (정규식, 긴 문자열 검색) | 이벤트 하나가 CPU를 2초 넘게 쓰면 멈춘다 |
| 길이를 속인 배열 (`{ length: 9e15 }`) | 배열 함수는 도는 중에 멈출 수 없어서, `runtime.js`가 100만 칸이 넘으면 미리 오류를 낸다. 같은 이유로 `Proxy`도 없앴다 |

하나를 멈춰도 힙이 비지 않으면 스크립트가 원인이 아니라고 보고, 힙이 더 차오르기 전에는 다른 스크립트를 멈추지 않습니다.

"조금씩 계속 쌓기"는 어림입니다. 스크립트가 붙잡고 있는 양은 잴 수 없어서, 메모리를 많이 쓰는 정상 게임이 대신 멈출 수도 있습니다. 도는 중에 멈출 수 없는 계산도 남아 있습니다. 함수가 아니라 문법이라 `runtime.js`에서 막을 수 없는 것도 있어서, 일부러 방을 세우려는 스크립트까지는 막지 못합니다. 완전히 나누려면 스크립트를 다른 프로세스에서 실행해야 합니다.

**JS 엔진은 스크립트마다 따로 만듭니다.** 함께 쓰면 한 게임이 `Object.prototype` 같은 기본 객체를 바꿨을 때 다른 게임까지 느려지고 메모리를 많이 씁니다. 따로 두는 비용은 방 하나에 약 1MB입니다.

## 플레이 화면

주소는 `/play/게임번호`이고, `?draft=1`을 붙이면 초안(테스트 플레이)입니다. Next.js 화면입니다.
**입장권 API(WORD-88)가 없어서 아직 접속되지 않습니다.** 그래서 이 화면으로 가는 버튼은 만들지 않았습니다.

| 순서 | 파일 (`front/src/`) | 볼 것 |
|---|---|---|
| 1 | `app/play/[gameId]/PlayPage.tsx` | 공개 상세 확인 → 입장권 → 연결. 화면을 떠나면 정리 |
| 2 | `domain/play/api.ts` | 입장권 받기와 웹소켓 주소 |
| 3 | `domain/play/messages.ts` | 방 서버와 주고받는 메시지 모양 (백엔드의 `room/Room.java`와 같다) |
| 4 | `domain/play/playSession.ts` | 3D 장면, 키보드 입력, 위치 보내기. React를 쓰지 않는다 |
| 5 | `domain/play/hudState.ts`, `components/PlayHud.tsx` | 순위표, 채팅, 알림, 스크립트 콘솔 |

**웹소켓은 백엔드에 직접 연결한다.** Vercel의 rewrites는 웹소켓을 넘겨 주지 않습니다. 쿠키가 실리지 않으므로 `POST /api/v1/ws-tickets`로 받은 입장권을 `/ws/play?ticket=...`에 붙입니다. 다시 연결할 때는 새로 받습니다.
요청의 `gameAppId`는 API 명세서를 따랐습니다. 테스트 플레이 여부(`draft`)와 응답(`ticket`)의 이름은 명세에 없어 화면에서 임시로 정했습니다. 다르게 만들면 `domain/play/api.ts`의 `issuePlayTicket`만 고치면 됩니다.

**떠날 때 반드시 지운다.** 브라우저는 3D 화면(WebGL)을 몇 개까지만 열어 줍니다. `stop()`이 연결, 장면, 키보드 이벤트를 한 번에 정리합니다.

three는 에디터와 플레이 화면이 `front/package.json`의 같은 버전을 씁니다. 에디터는 `lib/`로 복사한 파일을, 플레이 화면은 패키지를 바로 불러옵니다.

## 방 서버(Room)를 붙일 때

방 서버는 `room/`에 있습니다 (WORD-87). 데모의 `RoomManager`/`Room`이 쓰던 것은 이렇게 바꿨습니다.

| 데모 | 여기 |
|---|---|
| `g.draft` / `g.published` | `gameAppService.loadPlace(id, 0)` / `loadPlace(id, publishedVersion)` |
| 게임의 허용 도메인 | `gameAppService.findAllowedHosts(id, version)`. `loadPlace`와 같은 버전으로 부른다 |
| `stores.get/set(storeId, ...)` | 방을 열 때 `dataStoreService.open(id, LIVE 또는 DRAFT)`, 닫을 때 `close(...)`. 방 루프에서는 받은 `DataStore`의 `get/set`만 |
| `secrets.all(id)` | `gameSecretService.decryptAll(id)` (암호화 키가 없고 등록된 비밀키도 없으면 빈 Map) |
| (없음) | `HostApi.Target.saveToVocabulary`에서 `playVocabularyService.save(게임 id, 회원 id 또는 게스트면 null, 단어, done)`. `done`이 준 값은 방 루프에서 `vocabulary` 이벤트로 전달 |
| (없음) | `HostApi.Target.hasProduct` / `promptPurchase`: 방을 열 때 읽어 둔 목록으로 상품 확인, 확인 창 메시지를 그 플레이어에게만 전송. 게스트이거나 창이 이미 열려 있으면 이유를 돌려준다 |
| (없음) | 스크립트의 `join` 이벤트에 `owned`(가진 상품 코드 배열)를 넣고, 구매가 커밋된 뒤 회원 번호로 알림을 받아 그 회원의 지금 접속 모두에 `purchase` 이벤트(`playerId`, `code`)를 보낸다. 플레이어 번호는 접속할 때마다 바뀌므로 창을 띄울 때의 번호로 보내지 않는다 |

`loadPlace`는 권한을 확인하지 않습니다. 초안 방에 들어올 때는 방 서버가 주인인지 먼저 확인해야 합니다. 그래서 지금은 발행된 게임의 방만 열고, 초안 방은 로그인 확인이 생기는 웹소켓 입장권(WORD-88)에서 엽니다.

**붙이기 전에 막아야 하는 것**

- **암호화 키 교체:** 키를 바꾸면 `decryptAll`이 예외를 던집니다. 비밀키가 있는 게임도 방은 열리게 처리해야 합니다.

## 아직 안 한 것

- 웹소켓 입장권과 초안 방 (WORD-88). 생기면 에디터의 "테스트 플레이" 버튼(지금은 막아 둠)과 `/studio` 목록에 플레이 화면 링크를 연결하고, 운영 주소에서 두 탭으로 확인한다
- 플레이 화면의 터치 조작. 지금은 키보드와 마우스만 된다
- 샘플 게임의 체크포인트 이용권(코드 `CHECKPOINT`) 상품 등록. 개발용 샘플 데이터(`PlayDevInitData`)에 함께 넣는다 (상품 엔티티가 생긴 뒤). 그 전에는 판매대에 "준비 중"이 뜬다
- `market`의 구매 확인 창과 실제 구매 연결 (구매 API가 생긴 뒤)
- `korean`의 사전 기능(`isNoun`, `lookup`, `randomNoun`). 끝말잇기 샘플은 아직 `http.fetch`로 사전을 직접 부른다
- 초성 퀴즈 템플릿. 공식 게임이 만들어지면 샘플 파일로 추가한다
- 공개 목록의 플레이 인원 (방 서버가 생긴 뒤)
