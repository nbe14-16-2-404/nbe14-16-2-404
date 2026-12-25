// 채팅 말풍선을 언제 띄우고 지우는지 정한다. 그리는 일은 avatar.js의 createBubble이 한다.

const BUBBLE_MS = 6000;

/** 플레이어마다 말풍선을 하나씩만 띄운다. 지울 때는 띄울 때 받은 remove를 부른다 */
export class Bubbles {
  private readonly shown = new Map<
    string,
    { remove: () => void; hideAt: number }
  >();

  /** 앞서 띄운 것이 있으면 지우고 바꾼다. 시간도 처음부터 다시 센다 */
  show(id: string, now: number, create: () => () => void) {
    this.hide(id);
    this.shown.set(id, { remove: create(), hideAt: now + BUBBLE_MS });
  }

  hide(id: string) {
    this.shown.get(id)?.remove();
    this.shown.delete(id);
  }

  clear() {
    for (const id of [...this.shown.keys()]) this.hide(id);
  }

  /** 매 프레임 부른다. 시간이 다 된 것을 지운다 */
  expire(now: number) {
    for (const [id, { hideAt }] of this.shown) if (now >= hideAt) this.hide(id);
  }
}
