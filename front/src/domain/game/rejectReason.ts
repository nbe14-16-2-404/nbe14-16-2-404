// 단어 제출이 거절됐을 때 화면에 보여 줄 사유.
// 제목은 resultCode로 정하고, 자세한 설명은 서버가 준 msg를 쓴다.
// 서버 msg에는 "'지'(으)로 시작하는 단어를 입력해 주세요."처럼 그때그때 다른 내용이 들어 있어서, 화면에서 다시 만들지 않는다.
import { NETWORK_ERROR_CODE } from "@/domain/game/api";

export type RejectReason = {
  title: string;
  detail: string;
};

// 빈칸을 냈을 때의 사유. 입력 영역이 서버에 보내기 전에 직접 막을 때와, 서버가 400-1로 거절할 때 같은 문구를 쓴다.
export const EMPTY_WORD_REASON: RejectReason = {
  title: "단어를 입력해 주세요",
  detail: "빈칸은 제출할 수 없어요.",
};

// 표에 없는 코드(500-1 등)이거나 처리 중 예상 밖의 오류가 났을 때의 사유. 사용자가 할 수 있는 일은 다시 시도뿐이다.
export const UNKNOWN_REJECT_REASON: RejectReason = {
  title: "단어를 처리하지 못했어요",
  detail: "잠시 후 다시 시도해 주세요.",
};

// 대전이 이미 끝났을 때의 resultCode. 대전 화면은 이 코드를 받으면 대전을 다시 불러 결과 화면으로 바꾼다.
export const GAME_ALREADY_FINISHED = "400-6";

// resultCode별 제목. 서버 README의 에러 코드 표와 맞춘다.
const TITLES: Record<string, string> = {
  "400-1": EMPTY_WORD_REASON.title,
  "400-2": "앞 글자가 이어지지 않아요",
  "400-3": "이미 나온 단어예요",
  "400-4": "두 글자 이상 입력해 주세요",
  "400-5": "받을 수 없는 단어예요",
  [GAME_ALREADY_FINISHED]: "이미 끝난 대전이에요",
  "503-1": "사전에 연결할 수 없어요",
  [NETWORK_ERROR_CODE]: "단어를 보내지 못했어요",
};

// 서버 msg를 그대로 보여 주면 안 되는 코드의 설명.
// 400-1의 msg는 "name-NotBlank-must not be blank"처럼 개발자용 형식이고, 500-x는 사용자가 할 수 있는 일이 없다.
const DETAILS: Record<string, string> = {
  "400-1": EMPTY_WORD_REASON.detail,
  [NETWORK_ERROR_CODE]: "인터넷 연결을 확인하고 다시 시도해 주세요.",
};

/**
 * 거절 응답(resultCode, msg)을 화면에 보여 줄 사유로 바꾼다.
 * 표에 없는 코드(500-1 등)는 "잠시 후 다시 시도"로 안내한다.
 */
export function toRejectReason(resultCode: string, msg: string): RejectReason {
  const title = TITLES[resultCode];

  if (!title) return UNKNOWN_REJECT_REASON;

  return { title, detail: DETAILS[resultCode] ?? msg };
}
