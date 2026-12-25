// 다른 플레이어의 캐릭터. 서버가 초당 20번 주는 위치로 부드럽게 옮기고 동작을 맞춘다.
import type * as THREE from "three";

import {
  createAvatar,
  disposeAvatar,
  setAvatarScale,
  setAvatarTransparency,
} from "../../../public/studio/avatar.js";
import { animateMascot, attachMascot } from "../../../public/studio/mascot.js";
import type { Part, RoomPlayer, ServerMessage } from "./messages";
import { MoveGuess } from "./moveGuess";
import { Follower } from "./partMotion";
import { liftOf } from "./playerSize";

type Other = {
  avatar: THREE.Group;
  follower: Follower;
  yaw: number;
  scale: number;
  moveGuess: MoveGuess;
};

type Moved = Extract<ServerMessage, { t: "tick" }>["players"][number];

export class OtherPlayers {
  private readonly others = new Map<string, Other>();

  private readonly scene: THREE.Scene;

  constructor(scene: THREE.Scene) {
    this.scene = scene;
  }

  avatarOf(id: string) {
    return this.others.get(id)?.avatar;
  }

  add(p: RoomPlayer) {
    if (this.others.has(p.id)) return;
    const avatar = createAvatar(p.name, p.color);
    avatar.position.set(...p.p);
    this.scene.add(avatar);
    void attachMascot(avatar);
    const scale = p.scale ?? 1;
    setAvatarScale(avatar, scale);
    setAvatarTransparency(avatar, p.transparency ?? 0);
    this.others.set(p.id, {
      avatar,
      follower: new Follower(p.p),
      yaw: 0,
      scale,
      moveGuess: new MoveGuess(),
    });
  }

  remove(id: string) {
    const other = this.others.get(id);
    if (!other) return;
    this.scene.remove(other.avatar);
    disposeAvatar(other.avatar);
    this.others.delete(id);
  }

  clear() {
    for (const id of [...this.others.keys()]) this.remove(id);
  }

  /** 서버가 준 위치. 내 것도 섞여 온다 */
  receive(moved: Moved[]) {
    for (const p of moved) {
      const other = this.others.get(p.id);
      if (!other) continue;
      other.follower.receive(p.p, p.on);
      other.yaw = p.r;
    }
  }

  resize(id: string, scale: number) {
    const other = this.others.get(id);
    if (!other) return;
    other.follower.lift(liftOf(other.scale, scale));
    other.scale = scale;
    setAvatarScale(other.avatar, scale);
  }

  /** 매 프레임 부른다. 서버에서 받은 위치 쪽으로 부드럽게 따라간다 (보간) */
  advance(parts: Map<string, Part>, dt: number, now: number) {
    for (const { avatar, follower, yaw, moveGuess } of this.others.values()) {
      const moved = follower.advance(parts, Math.min(1, dt * 12));
      avatar.position.set(...follower.pos);
      avatar.rotation.y = yaw;
      const { speed, grounded } = moveGuess.guess(
        moved,
        follower.isRiding,
        dt,
        now,
      );
      animateMascot(avatar, speed, grounded, dt);
    }
  }
}
