# 로블록스에서 회원이 자기 게임을 만드는 방법 — 조사 노트

> 조사일: 2026-12-21 · 출처: Roblox Creator Hub 공식 문서, Roblox 뉴스룸, DevForum(공식 공지 위주)
> 목적: "로블록스 클론" 수준의 플랫폼을 설계하기 전에, 로블록스가 **크리에이터에게 무엇을 제공하는지** 구조적으로 파악한다.

---

## 1. 한 줄 요약

로블록스는 "게임"이 아니라 **엔진 + 에디터 + 호스팅 + 경제 시스템을 한 번에 제공하는 플랫폼**이다.
회원은 무료 에디터(Roblox Studio)에서 3D 공간을 만들고 Luau 스크립트로 규칙을 짠 뒤 **"Publish" 버튼 하나로 올리면**, 서버 운영·매칭·저장소·결제·유통을 전부 로블록스가 맡는다.

```
[크리에이터]                  [로블록스 플랫폼]                         [플레이어]
Roblox Studio ──Publish──▶ 클라우드에 Place 파일 저장 ──▶ 게임 서버 자동 생성 ◀── Roblox 클라이언트
 (맵 + 스크립트 + 에셋)       DataStore / 마켓 / 결제 / 검색·추천         (PC·모바일·콘솔)
```

---

## 2. 개발 흐름 (회원 입장에서 순서대로)

| 단계 | 하는 일 | 로블록스가 제공하는 것 |
|---|---|---|
| 1. 시작 | Studio 설치, 템플릿(Baseplate, 레이싱, 오비 등) 선택 | 무료 데스크톱 IDE, 템플릿 |
| 2. 월드 제작 | 파트(블록)·지형·모델 배치, 조명·물리 설정 | 3D 편집 도구, 지형 에디터, 물리 엔진 |
| 3. 에셋 | 직접 만들거나(Blender 등) **Creator Store(툴박스)**에서 가져오기, AI로 생성 | 에셋 마켓, 메시/이미지/오디오 업로드, Cube AI 3D 생성 |
| 4. 스크립팅 | Luau로 게임 규칙 작성 (서버 스크립트 / 클라이언트 스크립트) | 내장 스크립트 에디터(자동완성, 타입체크, 린트), 엔진 API |
| 5. 테스트 | Studio에서 Play / 로컬 서버 + 다중 클라이언트 시뮬레이션 | 에디터 안 플레이 테스트 |
| 6. 협업 | 여러 명이 같은 맵을 동시 편집 | **Team Create**(실시간 공동 편집), 패키지, 버전 기록 |
| 7. 공개 | File ▸ Publish to Roblox → 이름·설명·장르·공개 범위 설정 | 호스팅, 게임 페이지, 검색·추천 노출 |
| 8. 운영·수익 | 데이터 저장, 아이템 판매, 업데이트 | DataStore, 게임패스·개발자 상품, 분석 대시보드, 현금화(DevEx) |

---

## 3. 핵심 개념 정리

### 3-1. Experience / Place 구조
- **Experience(=게임)** 하나에 **Place(=맵/씬)** 여러 개가 들어간다. 유니티의 Scene, 언리얼의 Map에 해당.
- 새 프로젝트는 Place 1개로 시작하고, 로비·스테이지처럼 Place를 추가해 텔레포트로 연결한다.
- Place는 "인스턴스 트리" 파일이다. 모든 것이 `Workspace`, `ReplicatedStorage`, `ServerScriptService` 같은 **서비스 아래 객체(Instance)의 계층**으로 저장된다.

### 3-2. 스크립팅: Luau
- Lua 5.1 기반 + **점진적 타입 시스템**을 넣은 로블록스 자체 언어. 빠르고 작고 **샌드박스로 안전**하게 돌도록 설계됨.
- 사용자 코드는 파일 시스템·네트워크에 직접 접근 못 하고, 엔진이 허용한 API만 쓴다 → 플랫폼이 수백만 개의 "남이 짠 코드"를 안전하게 돌릴 수 있는 이유.
- 외부 에디터 지원: Studio의 **Script Sync**로 로컬 디스크에서 VS Code 등으로 편집 가능 (커뮤니티 도구 Rojo도 많이 씀).

### 3-3. 클라이언트-서버 모델 (가장 중요)
- 모든 게임은 **서버 권위(server-authoritative)** 구조. 로블록스가 게임마다 서버 인스턴스를 띄우고 플레이어를 접속시킨다.
- `Script`(서버에서 실행) vs `LocalScript`(플레이어 기기에서 실행)로 나뉜다.
- 서버 → 클라이언트로 상태가 자동 **복제(replication)**되지만, 클라이언트 변경은 서버로 넘어가지 않는다 (예전 옵션이던 FilteringEnabled가 이제 강제).
- 클라이언트가 뭔가 하려면 **RemoteEvent / RemoteFunction**으로 서버에 "요청"하고, 서버가 검증 후 반영 → 핵 방지.
- 크리에이터는 서버를 직접 운영하지 않는다. **네트워크 코드·서버 배포·스케일링을 전혀 몰라도 멀티플레이 게임이 된다**는 게 로블록스의 진짜 핵심 가치.

### 3-4. 데이터 저장: DataStoreService
- 플레이어 진행도·인벤토리 등을 키-값으로 저장하는 플랫폼 제공 DB. 크리에이터는 DB를 따로 안 만든다.
- 2026년부터 게임 단위 접근 한도·저장 용량 한도가 적용됐고, 대형 게임은 Extended Services로 추가 용량을 구매.
- Creator Hub에 Data Stores Manager(웹에서 데이터 조회·수정) 제공.

### 3-5. 에셋 생태계
- **Creator Store(툴박스)**: 모델·스크립트·플러그인·오디오를 공유·판매하는 마켓. 초보자는 남이 만든 걸 조합해서 게임을 만든다.
- **패키지**: 재사용 모델을 여러 Place에 링크해 한 번에 업데이트.
- **AI 도구**: Studio Assistant(코드·빌드 보조), **Cube 3D**(텍스트 → 3D 메시 생성, 일부 오픈소스, 2026년 CubePart로 확장).
- 제약: 커스텀 셰이더 불가 → 재질은 SurfaceAppearance / MaterialVariant로만 표현. (플랫폼이 모든 기기에서 돌아가게 하려고 자유도를 의도적으로 제한)

### 3-6. 수익화
- 가상화폐 **Robux** 기반.
- 게임 안 판매: **게임패스**(1회 구매 영구 혜택), **개발자 상품**(소모성 아이템), 구독, 아바타 아이템.
- **참여 기반 보상**: Premium 구독자가 내 게임에서 놀면 플레이 시간 비율로 Robux 지급.
- **DevEx**: 번 Robux를 현금으로 환전. 2025-09부터 1 Robux = $0.0038, 2026-06부터 미국 18세 이상 결제분은 조건부 $0.0054.
- 외부 연동: **Open Cloud API**로 DataStore, 에셋 업로드, 스토어 등록 등을 외부 서버/CI에서 호출 가능.

---

## 4. 우리 프로젝트에 주는 시사점

"로블록스 클론"이라고 부르려면 최소한 아래 **4개 축**이 있어야 한다. 게임 하나를 잘 만드는 것과는 다른 문제다.

| 축 | 로블록스 | 웹 클론으로 축소한다면 (예시) |
|---|---|---|
| ① 에디터 | Roblox Studio (데스크톱 IDE) | 브라우저 안 3D 에디터: 블록/모델 배치 + 속성 패널 + 코드 에디터(Monaco) |
| ② 사용자 스크립트 | Luau 샌드박스 + 엔진 API | 샌드박스 스크립트 런타임 (예: Lua-in-WASM, 또는 격리된 JS 런타임) + 우리가 정의한 API(`onPlayerJoin`, `part.Touched` 등) |
| ③ 실행·호스팅 | 서버 권위 게임 서버 자동 생성 + 복제 | 게임별 방(room) 서버를 띄우고 상태를 WebSocket으로 클라이언트에 동기화, 클라이언트 입력은 서버가 검증 |
| ④ 플랫폼 | 게임 목록·검색, DataStore, 마켓, 화폐 | 게임 페이지/목록, 게임별 키-값 저장 API, (선택) 에셋 공유·가상화폐 |

검토 포인트:
- **"웹이라서 안 된다"는 아니다.** 로블록스 규모는 불가능하지만, 위 4개 축을 단순화한 버전은 웹(Three.js/Babylon.js + WebSocket 서버)으로도 충분히 구현 사례가 있다. 어려운 건 렌더링이 아니라 **②사용자 코드를 안전하게 실행**하고 **③서버에서 상태를 동기화**하는 부분이다.
- 가장 큰 설계 결정은 **"회원이 무엇으로 게임을 만드는가"**: (a) 코드 작성형(로블록스와 동일), (b) 블록 코딩/노드형, (c) 미리 만든 부품 조합형(트리거·이벤트 설정만). 범위·난이도가 크게 달라진다.
- 다음 단계로 정할 것: 2D vs 3D, 스크립트 방식(a/b/c), 멀티플레이 필수 여부, MVP에 들어갈 축(①~④ 중 무엇까지).

---

## 출처

- [Roblox Studio Overview](https://create.roblox.com/docs/studio)
- [Get started for experienced creators](https://create.roblox.com/docs/onboarding)
- [Create and publish experiences and places](https://create.roblox.com/docs/production/publishing/publish-experiences-and-places)
- [Luau](https://create.roblox.com/docs/luau)
- [Data stores](https://create.roblox.com/docs/cloud-services/data-stores)
- [Extended Services for Data Stores (DevForum 공지)](https://devforum.roblox.com/t/extended-services-for-data-stores-is-now-available/4504347)
- [Creator Store (Open Cloud)](https://create.roblox.com/docs/cloud/reference/features/creator-store.md)
- [Creator Rewards](https://create.roblox.com/docs/creator-rewards)
- [Increasing DevEx — 8.5% (DevForum 공지)](https://devforum.roblox.com/t/increasing-devex-%E2%80%94-creators-will-now-earn-85-more/3920159)
- [U.S. 18+ exchange rate](https://create.roblox.com/docs/production/monetization/18-plus-devex-rate)
- [Introducing Roblox Cube](https://about.roblox.com/newsroom/2025/03/introducing-roblox-cube)
- [CubePart (2026)](https://about.roblox.com/newsroom/2026/05/cubepart-roblox-open-vocabulary-part-controllable-3d-generator)
- [Understanding Roblox networking and FilteringEnabled](https://medium.com/roblox-development/understanding-filteringenabled-part-1-3ccff00ba24c) (커뮤니티 글, 배경 설명용)
