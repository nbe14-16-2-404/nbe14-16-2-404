// DM 대화 화면의 메시지 목록을 다루는 순수 함수. 화면과 테스트가 함께 쓰려고 React와 API 호출 없이 따로 둔다.

// 서버의 DmMessageDto와 같은 모양. (API 응답, 실시간 수신 모두 이 모양으로 온다)
export type DmMessage = {
  id: number;
  senderId: number;
  receiverId: number;
  content: string;
  createdAt: string;
};

// 서버가 받는 내용 길이 (넘으면 400-1)
export const MAX_CONTENT_LENGTH = 500;

// 메시지를 합친다. 결과는 오래된 것부터(id 오름차순)이고 같은 메시지는 한 번만 들어간다.
// 같은 메시지가 여러 길로 올 수 있다: 보내기 응답과 실시간 수신, 실시간 수신과 다시 연결한 뒤의 기록 조회.
export function mergeMessages(
  existing: readonly DmMessage[],
  incoming: readonly DmMessage[],
): DmMessage[] {
  const byId = new Map<number, DmMessage>();
  for (const message of existing) byId.set(message.id, message);
  for (const message of incoming) byId.set(message.id, message);

  return [...byId.values()].sort((a, b) => a.id - b.id);
}

// 가장 최근 쪽(최근 것부터 30개)을 받았을 때 화면의 목록에 반영한다.
// 처음이거나, 받은 쪽이 화면의 목록과 이어지면 합친다. 이때 더 오래된 쪽의 위치(nextCursor)는 그대로 둔다.
// 이어지지 않으면(연결이 끊긴 동안 한 쪽보다 많은 메시지가 옴) 사이에 빠진 메시지가 생기므로,
// 화면의 목록을 버리고 받은 쪽으로 바꾼다. 빠진 채로 이어 붙이면 대화가 건너뛴 것을 알 수 없다.
export function applyLatestPage(
  existing: readonly DmMessage[],
  existingNextCursor: number | null,
  latest: { messages: readonly DmMessage[]; nextCursor: number | null },
): { messages: DmMessage[]; nextCursor: number | null } {
  const replace = () => ({
    messages: mergeMessages([], latest.messages),
    nextCursor: latest.nextCursor,
  });

  if (existing.length === 0 || latest.messages.length === 0) return replace();

  const newestExistingId = existing[existing.length - 1].id;
  const oldestLatestId = Math.min(...latest.messages.map((m) => m.id));

  // 받은 쪽에 더 오래된 메시지가 없으면(nextCursor가 null) 그 쪽이 대화 전체라 빠진 것이 없다.
  const connected =
    oldestLatestId <= newestExistingId || latest.nextCursor === null;
  if (!connected) return replace();

  return {
    messages: mergeMessages(existing, latest.messages),
    nextCursor: existingNextCursor,
  };
}

// 이 메시지가 그 상대와의 대화에 속하는지. 실시간으로 온 메시지를 지금 열어 둔 대화에 넣을지 정할 때 쓴다.
export function belongsTo(
  message: DmMessage,
  myId: number,
  otherId: number,
): boolean {
  return (
    (message.senderId === otherId && message.receiverId === myId) ||
    (message.senderId === myId && message.receiverId === otherId)
  );
}

// 보낼 수 있는 내용인지. 공백뿐이면 서버가 400-1로 거절한다.
export const canSend = (content: string) =>
  content.trim().length > 0 && content.length <= MAX_CONTENT_LENGTH;

// 주소의 with 값(대화 상대의 회원 id)을 읽는다. 숫자가 아니면 null.
export function parseMemberId(raw: string | null): number | null {
  if (raw === null || !/^[1-9]\d{0,15}$/.test(raw)) return null;

  return Number(raw);
}

export const dmUrl = (memberId: number) => `/dm?with=${memberId}`;
