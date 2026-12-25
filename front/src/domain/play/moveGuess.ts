// 다른 플레이어가 걷는지, 공중에 있는지 짐작한다.
// 서버는 위치만 보내고 속도와 점프 여부는 주지 않아서, 화면에서 움직인 만큼으로 정한다.
import type { Vec3 } from "./messages";

// 위아래로 이보다 빨리 움직이면(칸/초) 점프나 추락으로 본다
const AIR_SPEED = 4;
// 점프 꼭대기에서는 잠깐 느려진다. 그때 선 자세로 깜빡이지 않게 이만큼(ms) 더 공중으로 본다
const AIR_HOLD = 200;

/** 다른 플레이어 한 명의 움직임. 프레임마다 guess를 한 번 부른다 */
export class MoveGuess {
  private airUntil = -Infinity;

  /**
   * @param moved 이번 프레임에 스스로 움직인 만큼. 발판이 실어 나른 만큼은 뺀 값(Follower.advance)
   * @param isRiding 움직이는 발판에 서 있는지. 서 있으면 땅에 있는 것이 확실하다
   * @param dt 지난 프레임부터 지난 시간(초)
   * @param now 지금 시각(ms)
   */
  guess(moved: Vec3, isRiding: boolean, dt: number, now: number) {
    const seconds = Math.max(dt, 0.001); // 0으로 나누지 않게
    if (isRiding) this.airUntil = -Infinity;
    else if (Math.abs(moved[1]) / seconds > AIR_SPEED)
      this.airUntil = now + AIR_HOLD;
    return {
      speed: Math.hypot(moved[0], moved[2]) / seconds,
      grounded: now >= this.airUntil,
    };
  }
}
