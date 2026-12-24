// DM 안 읽은 개수를 다루는 순수 함수. 화면과 테스트가 함께 쓰려고 React와 API 호출 없이 따로 둔다.

// 상대 회원 id → 안 읽은 개수. 0인 상대는 들어 있지 않다.
export type UnreadCounts = ReadonlyMap<number, number>;

export const NO_UNREAD: UnreadCounts = new Map();

// 서버가 준 상대별 개수(GET /api/v1/dm/unread의 counts)로 만든다.
export function countsFromServer(
  counts: readonly { memberId: number; count: number }[],
): UnreadCounts {
  const result = new Map<number, number>();
  for (const { memberId, count } of counts)
    if (count > 0) result.set(memberId, count);

  return result;
}

// 그 상대에게서 메시지를 하나 더 받았다.
export function addUnread(
  counts: UnreadCounts,
  memberId: number,
): UnreadCounts {
  return new Map(counts).set(memberId, (counts.get(memberId) ?? 0) + 1);
}

// 그 상대의 개수를 정한다. 0 이하면 뺀다.
export function setUnread(
  counts: UnreadCounts,
  memberId: number,
  count: number,
): UnreadCounts {
  const result = new Map(counts);
  if (count > 0) result.set(memberId, count);
  else result.delete(memberId);

  return result;
}

// exceptMemberId를 넘기면 그 상대의 개수는 빼고 더한다. (지금 열어 둔 대화를 뺄 때)
export function totalUnread(
  counts: UnreadCounts,
  exceptMemberId?: number,
): number {
  let total = 0;
  for (const [memberId, count] of counts)
    if (memberId !== exceptMemberId) total += count;

  return total;
}

// 배지에 쓰는 글자. 자리를 많이 차지하지 않게 99를 넘으면 "99+"로 줄인다.
export function badgeText(count: number): string {
  return count > 99 ? "99+" : String(count);
}

// 실시간으로 받은 메시지를 안 읽은 개수에 더할지.
// 지금 읽고 있는 대화의 메시지는 대화 화면이 곧 읽음으로 표시하므로 더하지 않는다. 더했다 빼면 메뉴의 숫자가 깜빡인다.
// readingMemberId는 "열어 두었고 서버와 맞춰진" 대화의 상대다. 기록을 받는 중이거나 받지 못한 대화는 읽음 표시가
// 보장되지 않으므로 null이어야 한다. 탭이 보이지 않으면 읽은 것이 아니므로 더한다.
export function shouldCountLive({
  senderId,
  readingMemberId,
  pageVisible,
}: {
  senderId: number;
  readingMemberId: number | null;
  pageVisible: boolean;
}): boolean {
  return !(pageVisible && senderId === readingMemberId);
}

// 지금 읽음으로 표시할 메시지 id. 표시할 것이 없으면 null.
// syncedId는 대화 화면이 빠짐없이 받은 곳(없으면 null), markedReadId는 이미 표시한 곳이다.
// 탭이 보이지 않으면 읽은 것이 아니므로 미룬다. 받은 메시지가 없는 대화(0)는 표시할 것이 없다.
export function readTarget({
  pageVisible,
  syncedId,
  markedReadId,
}: {
  pageVisible: boolean;
  syncedId: number | null;
  markedReadId: number;
}): number | null {
  if (!pageVisible || syncedId === null || syncedId <= markedReadId)
    return null;

  return syncedId;
}

// 서버에서 받은 개수를 쓸지("apply"), 다시 받을지("retry").
// 받는 사이 개수가 바뀌었으면(메시지를 받음, 읽음 표시) 그 응답이 그 변화를 담았는지 알 수 없어 다시 받는다.
// 메시지가 계속 오면 끝나지 않으므로 maxTries번째에는 그대로 쓴다.
export function fetchDecision({
  versionAtStart,
  versionNow,
  tries,
  maxTries,
}: {
  versionAtStart: number;
  versionNow: number;
  tries: number;
  maxTries: number;
}): "apply" | "retry" {
  return versionAtStart !== versionNow && tries < maxTries ? "retry" : "apply";
}

// 읽음 표시 응답의 개수를 쓸지. 그 상대에게 더 뒤까지 읽음 표시를 요청한 적이 있으면 쓰지 않는다.
// 응답은 보낸 순서대로 오지 않는다. 늦게 온 옛 응답의 개수(그때 남아 있던 수)가 최신 개수를 덮으면 안 된다.
export function isLatestReadRequest(
  requestedMessageId: number,
  latestRequestedMessageId: number | undefined,
): boolean {
  return (
    latestRequestedMessageId === undefined ||
    requestedMessageId >= latestRequestedMessageId
  );
}

// 읽음 표시가 실패했을 때 다시 보내기까지 기다리는 시간(ms). 더 보내지 않을 때는 null.
// failures는 이번까지 연달아 실패한 횟수다. 계속 실패하면 그만두고, 다시 연결되거나 새 메시지가 올 때 다시 보낸다.
export const MARK_READ_RETRY_DELAYS_MS = [2000, 5000, 15000];

export function markReadRetryDelay(failures: number): number | null {
  return MARK_READ_RETRY_DELAYS_MS[failures - 1] ?? null;
}
