// 게임 방 연결이 끊겼을 때 다시 연결할지, 얼마 뒤에 할지 정한다.

// 끊긴 뒤 기다리는 시간(초). 서버가 다시 켜지는 데 1분 넘게 걸리기도 해서 모두 더하면 90초가 되게 했다.
export const RETRY_DELAYS = [1, 2, 4, 8, 15, 30, 30];
// 이만큼 이어졌으면 제대로 연결된 것으로 보고 횟수를 처음부터 센다.
// 바로 되돌리면, 들어가자마자 끊기는 방에 끝없이 다시 들어간다.
const STABLE_MS = 30_000;

// 방 서버가 이유를 알리고 거절할 때 쓰는 종료 코드 (백엔드의 PlaySocketHandler, RoomManager.GAME_HIDDEN).
// 방이 꽉 참, 비공개 처리 등이라 다시 연결해도 들어갈 수 없다.
// 이유 글이 있는지로는 가릴 수 없다. 서버가 꺼질 때도 이유가 붙어 온다.
const REJECTED_CODES = [1007, 1008];

export const isRejected = (closeCode: number) =>
  REJECTED_CODES.includes(closeCode);

/** API가 실패한 까닭이 서버가 잠시 답하지 못해서인지. 서버가 거절한 것이면 false */
export const isTemporary = (resultCode?: string) =>
  !resultCode || resultCode.startsWith("5");

export class Reconnector {
  private tries = 0;
  /** 마지막으로 방에 들어간 때. 한 번도 못 들어갔으면 null */
  private joinedAt: number | null = null;
  private isJoined = false;

  /** 한 번이라도 방에 들어갔는지 */
  get hasJoined() {
    return this.joinedAt !== null;
  }

  joined(now: number) {
    this.joinedAt = now;
    this.isJoined = true;
  }

  /**
   * 끊겼거나 다시 연결하지 못했을 때 부른다. 다음 시도까지 기다릴 시간(ms)을 준다. 그만둘 때는 null.
   * 한 번도 들어간 적이 없으면 다시 시도하지 않는다. 처음부터 안 되는 것은 바로 알린다.
   */
  nextDelay(now: number): number | null {
    if (this.joinedAt === null) return null;
    if (this.isJoined && now - this.joinedAt >= STABLE_MS) this.tries = 0;
    this.isJoined = false;

    const delay = RETRY_DELAYS[this.tries++];
    return delay === undefined ? null : delay * 1000;
  }
}
