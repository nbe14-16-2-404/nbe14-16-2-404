// TODO(단어 제출 API 머지 후 삭제): 단어 제출 API(POST /api/v1/games/{gameId}/turns)가 dev에 들어오면
// submitWord 호출을 client.POST("/api/v1/games/{gameId}/turns", ...)로 바꾸고 이 파일을 지운다.
// 응답 모양은 노션 명세(GameTurnCreateResBody: userTurn, botTurn, game)를 따른다.
import type { components } from "@/global/backend/apiV1/schema";

type GameDto = components["schemas"]["GameDto"];

// 목업 단어의 id는 1부터 매기는 가짜 값이라 실제 DB 단어와 다르다. 이 id로 단어장에 저장하면 엉뚱한 단어가 들어간다.
// 그래서 목업인 동안 단어 저장 버튼을 막는다. 이 파일을 지우면 GamePage의 import가 깨지므로 막는 코드도 함께 지우게 된다.
export const MOCK_SAVE_DISABLED_REASON =
  "단어 제출이 연결되면 저장할 수 있어요.";

// 턴 타입은 서버 응답(GameDto.turns)과 같은 schema 타입을 쓴다. 목업을 지워도 화면 코드의 타입은 그대로 쓸 수 있다.
export type WordDto = components["schemas"]["WordDto"];
export type GameTurnDto = components["schemas"]["GameTurnDto"];

export type SubmitWordResult =
  | {
      ok: true;
      userTurn: GameTurnDto;
      botTurn: GameTurnDto | null; // 봇이 단어를 잇지 못하면 null
      game: GameDto; // 봇이 단어를 잇지 못하면 FINISHED / WIN / NO_WORD
    }
  | { ok: false; resultCode: string; msg: string };

const MOCK_BOT_WORDS: Omit<WordDto, "id">[] = [
  {
    name: "과일",
    meaning: "사과, 배, 포도 따위와 같이 먹을 수 있는 나무의 열매.",
    partOfSpeech: "명사",
  },
  {
    name: "일기",
    meaning: "날마다 겪은 일이나 생각, 느낌 따위를 적는 개인의 기록.",
    partOfSpeech: "명사",
  },
  {
    name: "기차",
    meaning: "기관차에 여객차나 화물차를 연결하여 궤도 위를 운행하는 차량.",
    partOfSpeech: "명사",
  },
  {
    name: "차표",
    meaning: "차를 타기 위하여 돈을 주고 사는 표.",
    partOfSpeech: "명사",
  },
  {
    name: "표정",
    meaning: "마음속에 품은 감정이나 정서 따위의 심리 상태가 겉으로 드러남.",
    partOfSpeech: "명사",
  },
  { name: "정원", meaning: "집 안에 있는 뜰이나 꽃밭.", partOfSpeech: "명사" },
  {
    name: "원숭이",
    meaning: "긴꼬리원숭잇과와 꼬리없는원숭잇과의 동물을 통틀어 이르는 말.",
    partOfSpeech: "명사",
  },
  {
    name: "이름",
    meaning: "다른 것과 구별하여 부르기 위하여 붙이는 말.",
    partOfSpeech: "명사",
  },
  {
    name: "자동차",
    meaning:
      "원동기를 장치하여 그 동력으로 바퀴를 굴려서 레일 없이 땅 위를 움직이도록 만든 차.",
    partOfSpeech: "명사",
  },
];

let nextWordId = 1;

// 목업: 대전마다 서버 대신 브라우저 메모리에 턴을 둔다. (새로고침하면 사라진다)
const turnsByGame = new Map<number, GameTurnDto[]>();

export function submitWord(
  game: GameDto,
  input: string,
): Promise<SubmitWordResult> {
  const gameId = game.id;
  const name = input.trim();
  // 처음 내는 단어면 서버가 준 턴(game.turns)에서 시작한다. 새로고침해도 서버에 저장된 턴과 이어지게 하기 위함
  const turns = turnsByGame.get(gameId) ?? game.turns;
  const lastWord = turns.at(-1)?.word.name;

  const fail = (resultCode: string, msg: string): Promise<SubmitWordResult> =>
    Promise.resolve({ ok: false, resultCode, msg });

  if (name.length < 2) return fail("400-4", "두 글자 이상 입력해 주세요.");
  if (lastWord && name[0] !== lastWord.at(-1)) {
    return fail(
      "400-2",
      `"${lastWord.at(-1)}"(으)로 시작하는 단어를 입력해 주세요.`,
    );
  }
  if (turns.some((turn) => turn.word.name === name))
    return fail("400-3", "이미 나온 단어예요.");

  const userTurn: GameTurnDto = {
    turnNumber: turns.length + 1,
    playerType: "USER",
    word: {
      id: nextWordId++,
      name,
      meaning: "(목업) 뜻 정보 없음",
      partOfSpeech: "명사",
    },
  };

  const used = new Set([...turns.map((turn) => turn.word.name), name]);
  const botWord = MOCK_BOT_WORDS.find(
    (word) => word.name[0] === name.at(-1) && !used.has(word.name),
  );

  const botTurn: GameTurnDto | null = botWord
    ? {
        turnNumber: turns.length + 2,
        playerType: "BOT",
        word: { id: nextWordId++, ...botWord },
      }
    : null;

  const nextTurns = [...turns, userTurn, ...(botTurn ? [botTurn] : [])];
  turnsByGame.set(gameId, nextTurns);

  return Promise.resolve({
    ok: true,
    userTurn,
    botTurn,
    // 서버처럼 대전 상태를 돌려준다. 화면은 이 값을 그대로 쓴다.
    // 실제 API의 GameDto처럼 지금까지의 턴(turns)과 다음 글자(nextChar)도 채운다.
    game: botTurn
      ? {
          ...game,
          turns: nextTurns,
          nextChar: botTurn.word.name.at(-1) ?? game.nextChar,
        }
      : {
          ...game,
          turns: nextTurns,
          status: "FINISHED",
          result: "WIN",
          endReason: "NO_WORD",
          endedAt: new Date().toISOString(),
        },
  });
}
