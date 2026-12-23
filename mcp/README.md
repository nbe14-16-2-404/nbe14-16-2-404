# 게임 제작 MCP 서버

Claude에게 말로 부탁해 플랫폼의 게임을 만들고 고치게 하는 프로그램입니다. 내 컴퓨터에서 실행 중인 백엔드에만 연결합니다.

```
사용자 → Claude → 이 프로그램 → 백엔드 API → 초안 저장 → 에디터·테스트 플레이에서 확인
```

## 쓰는 방법

1. 백엔드(8080)와 프론트(3000)를 켭니다.
2. 라이브러리를 설치합니다. (처음 한 번)

   ```sh
   cd mcp
   pnpm install
   ```

3. 같은 폴더에서 Claude Code에 등록합니다. (처음 한 번) `user1`은 개발용 샘플 회원입니다.

   ```sh
   claude mcp add game-studio -e PLATFORM_USERNAME=user1 -e PLATFORM_PASSWORD=1234 -- node "$PWD/src/index.js"
   ```

4. Claude를 새로 켜고 부탁합니다. 예: "game-studio로 용암을 뛰어넘는 게임을 만들어 줘"

에디터에서 열어 보려면 브라우저도 같은 회원으로 로그인해야 합니다.

| 환경 변수 | 처음 값 |
|---|---|
| `PLATFORM_USERNAME`, `PLATFORM_PASSWORD` | 없음 (꼭 필요) |
| `PLATFORM_API_URL` | `http://localhost:8080` |
| `PLATFORM_WEB_URL` | `http://localhost:3000` |

## 도구

| 도구 | 하는 일 |
|---|---|
| `get_script_api` | 스크립트에서 쓸 수 있는 기능. 에디터의 `script-api.d.ts`를 그대로 읽는다 |
| `list_games`, `get_game` | 내 게임 목록과 정보 |
| `list_templates`, `create_game` | 예시 목록, 새 게임 만들기 |
| `get_parts`, `update_parts` | 블록 읽기, 한 번에 지우고 고치고 더하기 |
| `get_script`, `save_script`, `edit_script`, `delete_module` | 스크립트 읽기, 통째로 저장, 한 곳만 바꾸기, 모듈 지우기 |
| `update_game_info` | 이름과 설명 바꾸기 |

**발행, 게임 삭제, 비밀키, 허용 도메인은 일부러 넣지 않았습니다.** 다른 사람에게 보이거나 되돌릴 수 없는 일은 사람이 에디터에서 합니다.

## 알아 둘 점

- **Claude가 고친 뒤에는 에디터를 새로고침하세요.** 새로고침하지 않고 저장하면 Claude가 바꾼 것이 지워질 수 있습니다.
- 반대로 사람이 에디터에서 고친 스크립트를 Claude가 모른 채 덮어쓰는 것은 막습니다. 마지막으로 읽은 내용과 다르면 다시 읽게 합니다.
- **같은 회원으로 켜 둔 브라우저는 로그인이 풀릴 수 있습니다.** 플랫폼은 로그인할 때마다 앞의 로그인을 끝냅니다. 길어도 20분 안에 풀리며, 다시 로그인하면 됩니다. 이 프로그램은 풀리면 스스로 다시 로그인합니다.
- Claude는 스크립트를 실행해 볼 수 없습니다. 문법 오류만 알 수 있으므로 테스트 플레이로 확인해야 합니다.
- 비밀번호를 설정에 적는 방식이라 `localhost`가 아닌 서버에는 연결하지 않습니다.

## 코드

| 순서 | 파일 | 볼 것 |
|---|---|---|
| 1 | `src/index.js` | 환경 변수를 읽고 서버를 켠다 |
| 2 | `src/server.js` | 도구 목록과 Claude에게 주는 안내 |
| 3 | `src/drafts.js` | 최신 초안을 읽어 바꿀 곳만 바꾸고 저장한다. 같은 게임은 한 번에 하나씩 고친다 |
| 4 | `src/platform.js` | 로그인과 API 호출 |

테스트는 `pnpm test`로 실행합니다. 아직 CI에서는 돌지 않습니다.
