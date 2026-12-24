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

// 화면이 들고 있는 대화 상태.
// syncedId는 "기록 조회로 빠짐없이 받은 것이 확인된 가장 새 메시지의 id"다. 아직 한 쪽도 받지 못했으면 null.
// 목록의 가장 새 메시지와 다를 수 있다. 실시간으로 온 메시지와 내가 보낸 메시지는 목록 끝에 붙지만,
// 그 앞이 빠짐없이 이어져 있는지는 알 수 없기 때문이다. (연결이 끊긴 동안에도 내가 보낸 메시지는 붙는다)
export type ConversationState = {
  messages: DmMessage[];
  // 더 오래된 메시지가 있으면 그 위치. 없으면 null. syncedId가 null인 동안에는 "아직 모름"이다.
  nextCursor: number | null;
  syncedId: number | null;
};

export const EMPTY_CONVERSATION: ConversationState = {
  messages: [],
  nextCursor: null,
  syncedId: null,
};

// 가장 최근 쪽(최근 것부터 30개)을 받았을 때 화면의 대화 상태에 반영한다.
export function applyLatestPage(
  state: ConversationState,
  latest: { messages: readonly DmMessage[]; nextCursor: number | null },
): ConversationState {
  const ids = latest.messages.map((m) => m.id);
  const newestLatestId = ids.length === 0 ? null : Math.max(...ids);
  // 목록에 이미 있던 메시지 중 받은 쪽보다 새 것은, 서버가 이 쪽을 만든 뒤에 실시간으로 왔거나 내가 보낸 것이다.
  // 그 사이에 놓친 메시지가 있었다면 그것도 실시간으로 왔을 것이므로, 받은 쪽에 빠짐없이 이어진다.
  // (연결이 끊겨 놓친 메시지는 그때까지 받은 어떤 메시지보다도 id가 커서, 이 범위 안에 들어오지 않는다)
  // 그래서 이 쪽을 반영한 뒤에는 목록의 가장 새 메시지까지 빠짐없이 받은 것이다.
  const newestOf = (messages: readonly DmMessage[]) =>
    messages.length === 0 ? 0 : messages[messages.length - 1].id;
  const oldestLatestId = ids.length === 0 ? null : Math.min(...ids);

  // 처음 받은 쪽. 그 전에 실시간으로 왔거나 내가 보낸 메시지가 목록에 있을 수 있는데,
  // 그것들은 받은 쪽에 들어 있거나 그보다 새 것이라 합치면 이어진다. 더 오래된 쪽의 위치는 받은 값을 쓴다.
  if (state.syncedId === null) {
    const messages = mergeMessages(state.messages, latest.messages);

    return {
      messages,
      nextCursor: latest.nextCursor,
      // 대화가 비어 있으면 0이다. "한 쪽을 받았다"는 뜻이고, 어떤 메시지 id보다도 작다.
      syncedId: newestOf(messages),
    };
  }

  // 다시 받았는데 비어 있으면 바뀐 것이 없다.
  if (newestLatestId === null || oldestLatestId === null) return state;

  // 받은 쪽이 지난번에 빠짐없이 받은 곳과 겹치거나, 받은 쪽이 대화 전체면(nextCursor가 null) 빠진 것이 없다.
  // 이때는 합치고, 앞서 더 불러온 옛 메시지와 그 위치를 그대로 둔다.
  if (oldestLatestId <= state.syncedId || latest.nextCursor === null) {
    const messages = mergeMessages(state.messages, latest.messages);

    return {
      messages,
      nextCursor: latest.nextCursor === null ? null : state.nextCursor,
      syncedId: Math.max(state.syncedId, newestOf(messages)),
    };
  }

  // 겹치지 않으면 사이에 받지 못한 메시지가 있다 (연결이 끊긴 동안 한 쪽보다 많이 옴).
  // 빠진 채로 이어 붙이면 대화가 건너뛴 것을 알 수 없으므로, 받은 쪽부터 다시 시작한다.
  // 받은 쪽보다 새 메시지(조회하는 사이 실시간으로 온 것)는 받은 쪽에 이어지므로 남긴다.
  // 빠진 구간과 그 앞은 "이전 메시지 더 보기"로 다시 받을 수 있다.
  const messages = mergeMessages(
    state.messages.filter((m) => m.id > newestLatestId),
    latest.messages,
  );

  return {
    messages,
    nextCursor: latest.nextCursor,
    syncedId: newestOf(messages),
  };
}

// 실시간으로 온 메시지를 목록에 붙인다.
// caughtUp은 "지금 목록이 서버와 맞춰져 있고 연결이 이어지고 있다"는 뜻이다. 그때 상대에게서 온 메시지는
// 앞의 것에 빠짐없이 이어지므로 받은 곳(syncedId)도 함께 올린다. 올리지 않으면, 실시간으로 한 쪽보다 많이
// 받은 뒤 다시 연결됐을 때 빠진 것이 없는데도 목록을 새로 시작해서 읽던 자리를 잃는다.
// 다시 연결된 뒤 최근 쪽을 반영하기 전(caughtUp이 false)에는 끊긴 동안 놓친 메시지가 있을 수 있어 올리지 않는다.
// 내가 보낸 메시지(fromMe)도 올리지 않는다. 연결이 끊긴 동안에도 보낼 수 있기 때문이다.
export function applyLiveMessage(
  state: ConversationState,
  message: DmMessage,
  { caughtUp, fromMe }: { caughtUp: boolean; fromMe: boolean },
): ConversationState {
  const canAdvance = caughtUp && !fromMe && state.syncedId !== null;

  return {
    ...state,
    messages: mergeMessages(state.messages, [message]),
    syncedId:
      canAdvance && state.syncedId !== null
        ? Math.max(state.syncedId, message.id)
        : state.syncedId,
  };
}

// 보낸 뒤 입력창에 남길 글. 보내는 동안 이어서 쓴 글은 지우지 않는다.
// 보낸 내용 뒤에 이어 썼으면 보낸 부분만 걷어 내고, 내용을 고쳤으면 그대로 둔다.
export function draftAfterSent(current: string, sent: string): string {
  if (current === sent) return "";
  if (current.startsWith(sent)) return current.slice(sent.length).trimStart();

  return current;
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
