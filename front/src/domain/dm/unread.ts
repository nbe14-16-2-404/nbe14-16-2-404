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
