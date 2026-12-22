# Blox — 로블록스식 게임 제작 플랫폼 가능성 데모

"회원이 **웹 에디터**에서 맵을 만들고 **서버 스크립트**로 규칙을 짜서 **발행**하면, 누구나 **같은 맵에서 함께 플레이**한다"가
웹 + Spring Boot + GraalJS 로 되는지 보여주는 데모입니다. 3D 엔진 하나에 2D 모드를 얹는 구조(A안)입니다.

## 실행

```bash
./gradlew bootRun
```

→ http://localhost:8095 (데이터는 `./data/`. 지우면 샘플 3개로 초기화)

테스트(스크립트 샌드박스):

```bash
./gradlew test
```

## 데모 순서 (5분)

1. 목록에서 **사라지는 발판 오비 ▶ 플레이**. `WASD` 이동, `Space` 점프, 마우스 드래그로 카메라.
   - 노란 발판을 밟으면 주황 → 사라짐 → 3초 뒤 복구 (서버 스크립트가 블록을 바꾸면 모두에게 반영)
   - 빨간 용암에 닿으면 처음으로, 초록 골에 닿으면 클리어 횟수가 **DataStore** 에 저장됨 (서버 재시작해도 남음)
2. **탭을 하나 더** 열고(닉네임은 탭마다 따로) 같은 게임에 들어가면 서로 보입니다 = 멀티플레이.
3. **코인 점프 2D**: 같은 엔진·같은 스크립트 API, 카메라만 옆에서 보는 2D 모드.
4. **끝말잇기 아레나**: `Enter` 로 채팅을 열고 `!시작`. 혼자면 봇과 대결합니다.
   - 차례인 사람 발판이 초록색, 전광판(블록의 `text`)에 단어와 남은 시간
   - 채팅으로 단어 입력 → 서버 스크립트가 끝말·두음법칙·중복 검사 → 시간 안에 못 이으면 발판이 사라져 용암으로
   - 에디터 오른쪽 **게임 설정 · 외부 API** 에 비밀키 `STDICT_KEY`(표준국어대사전 Open API 키)를 넣으면
     `http.fetch` 로 사전에 있는 명사인지까지 확인합니다. 키가 없으면 단어 검사는 생략하고, 봇은 내장 단어 목록을 씁니다.
5. **새 게임 만들기** → 에디터에서 `＋ 블록`, 끌어서 이동/크기 조절, 속성 패널에서 이름·색 변경
   → 아래 server.js 에 규칙 작성 → `▶ 테스트 플레이`(저장본으로 새 방) → `발행` → 목록에서 누구나 플레이.
   - 코드 칸은 VS Code 편집기(Monaco)라서 스크립트 API 자동완성과 오류 밑줄이 나옵니다. `⛶ 코드 크게 보기`로 넓게 볼 수 있습니다.
   - 발행하지 않은 게임은 목록에서 `삭제`할 수 있습니다.

## 로블록스와 대응표

| 로블록스 | 이 데모 | 파일 |
|---|---|---|
| Roblox Studio | 웹 에디터 (탐색기·속성·뷰·스크립트) | `static/editor.html`, `static/js/editor.js`, `editor-layout.js`(배치), `code-editor.js`(Monaco) |
| Roblox Player | 플레이 화면 | `static/play.html`, `static/js/play.js` |
| 엔진 (렌더링·캐릭터 물리) | Three.js 장면 + 상자 충돌 | `static/js/engine.js` |
| Place 파일 (Workspace 의 Part 들) | `Place` = 블록 목록 + 스크립트 + 3d/2d | `game/Place.java`, `game/Part.java` |
| Luau 스크립트 + 샌드박스 | JS 스크립트 + GraalJS 샌드박스 | `script/ServerScript.java`, `resources/script/runtime.js` |
| 게임 서버 인스턴스 | 방(Room): 20Hz 루프, 서버 권위 | `room/Room.java` |
| 서버 배정 | RoomManager: 게임·버전별 방 | `room/RoomManager.java` |
| Publish / 버전 | draft 저장 ↔ published 발행 | `game/GameController.java` |
| DataStoreService | 게임별 키-값 저장 | `game/DataStoreService.java` |
| leaderstats | `player.setStat()` → 순위표 | `Room.setStat` |
| 채팅 (Player.Chatted) | 채팅창 → `players.onChat` | `Room.onChat`, `play.js` |
| SurfaceGui / TextLabel | 블록 `text` → 앞뒤 면에 글자 | `engine.js` `applyText` |
| HttpService | `await http.fetch()` (허용 도메인·비밀키) | `net/HttpGateway.java` |

## 읽는 순서 (추천)

1. `resources/samples/fade-obby.json` 의 `script` — 회원이 쓰는 코드가 어떻게 생겼는지
2. `resources/script/runtime.js` — 그 API(workspace, players, after ...)가 어떻게 만들어지는지
3. `script/HostApi.java` → `script/ServerScript.java` — JS 와 Java 의 경계, 샌드박스
4. `room/Room.java` — 입장 → 틱(타이머 → 닿음 판정 → 바뀐 것만 전송) → 퇴장
5. `static/js/play.js` → `engine.js` — 내 캐릭터는 브라우저가 움직이고 위치만 보낸다
6. `static/js/editor.js` — 에디터는 같은 SceneView 로 그린다 (보이는 것 = 플레이 화면)

## 끝말잇기를 만들며 추가한 것

끝말잇기 하나를 위해 게임 전용 코드를 넣지 않고, **어떤 게임이든 쓸 수 있는 플랫폼 기능 3개**를 늘렸습니다.
게임 규칙은 전부 회원 스크립트([`samples/word-chain.server.js`](src/main/resources/samples/word-chain.server.js))에 있습니다.

1. **채팅 → `players.onChat`**: 플레이어 입력을 서버 스크립트로 받는 통로.
2. **블록 `text`**: 월드 안에 글자를 보여주는 방법 (전광판, 이름표).
3. **`http.fetch`**: 외부 API 호출. 요청은 다른 스레드에서 기다리고 응답은 방 루프에 작업으로 돌아오기 때문에,
   사전 응답이 늦어도 게임은 멈추지 않습니다. 회원 코드는 `await` 만 쓰면 됩니다.
   - 게임 설정의 허용 도메인만, https 만, 내부망으로 풀리는 도메인 차단, 요청당 5초·응답 1MB·분당 120회
   - 비밀키는 스크립트에 값이 절대 들어오지 않습니다. `http.secret('KEY')` 는 `{{secret:KEY}}` 자리표시자만 주고, 요청 직전에 플랫폼이 채웁니다.

## 핵심 설계 4가지

1. **서버 권위 + 캐릭터는 클라이언트 소유**: 블록·규칙·점수는 서버에만 있고 클라이언트는 그리기만 한다.
   단, 내 캐릭터 이동은 입력 지연을 없애려고 브라우저가 계산하고, 서버는 "너무 빨리 움직였는지"만 검사한다 (로블록스의 Network Ownership 과 같은 생각).
2. **방마다 스레드 하나**: 방의 모든 일은 한 스레드에서 순서대로 처리한다. 락이 필요 없고, 스레드 안전하지 않은 GraalJS 도 안전하다.
3. **스크립트 경계는 문자열**: 회원 JS ↔ Java 는 JSON 문자열과 숫자만 주고받는다. Java 객체가 JS 로 새어 나가지 않는다.
   무한 루프는 실행 문장 수 제한으로 끊고, 스크립트만 멈춘다(방은 계속 돈다).
4. **2D = 같은 엔진의 모드**: 블록 데이터·스크립트 API·서버 코드는 완전히 같다. 카메라(직교, 옆에서)와 조작(z 고정)만 다르다.

## 데모라서 빠진 것 (실서비스로 가려면)

- 로그인·권한(누구나 아무 게임이나 편집 가능), 관리자 심사, 신고
- 블록 회전, 메시·이미지·사운드 에셋, 물리(밀리는 물체), 캐릭터 애니메이션
- 클라이언트 스크립트(LocalScript)와 UI 스크립팅, RemoteEvent
- 방 인원 제한·여러 서버 분산, 메모리 제한(Oracle GraalVM 의 격리 정책 필요)
- Three.js 와 Monaco 를 CDN 에서 불러옴 → 실제로는 번들링
- 비밀키를 평문 파일(`data/secrets`)에 저장 → 실제로는 암호화 저장(이전 데모의 SecretCipher)이나 비밀 관리 서비스
- 에디터 협업(Team Create), 블록 편집 실행 취소
