// 블록 클릭을 정하는 규칙. 실제 클릭은 playSession이 받고, 서버(Room.onClick)가 한 번 더 확인한다.
import type { Part, Vec3 } from "./messages";

/** 클릭할 수 있는 거리(캐릭터 중심에서 블록 표면까지). 서버 Room.java의 MAX_CLICK_DISTANCE와 같아야 한다 */
export const MAX_CLICK_DISTANCE = 32;
// 누르고 뗄 때까지 이만큼(px)보다 많이 움직였으면 클릭이 아니라 시점을 돌린 것이다.
const MAX_CLICK_MOVE = 5;

/** 캐릭터가 그 블록을 클릭할 수 있을 만큼 가까운지 */
export const canReach = (pos: Vec3, part: Part) =>
  Math.hypot(
    ...pos.map((v, i) =>
      Math.max(0, Math.abs(v - part.position[i]) - part.size[i] / 2),
    ),
  ) <= MAX_CLICK_DISTANCE;

/** 마우스 왼쪽 버튼을 누른 채 얼마나 움직였는지 모아, 클릭인지 끌기인지 가린다 */
export class ClickGesture {
  /** 누른 뒤 움직인 거리. 누르고 있지 않으면 null */
  private moved: number | null = null;

  down(button: number) {
    this.moved = button === 0 ? 0 : null;
  }

  move(dx: number, dy: number) {
    // 끌고 갔다가 제자리로 돌아와도 클릭이 아니게, 떨어진 거리가 아니라 움직인 거리를 더한다.
    if (this.moved !== null) this.moved += Math.hypot(dx, dy);
  }

  /** 버튼을 뗐다. 클릭이면 true */
  up() {
    const isClick = this.moved !== null && this.moved <= MAX_CLICK_MOVE;
    this.moved = null;
    return isClick;
  }
}
