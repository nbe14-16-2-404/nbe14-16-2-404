// 맵 편집의 되돌리기·다시 실행. 화면(DOM)과 Three.js 를 모르는 순수한 기록 부분이라 editor.js 에서 떼어 놓았다.
//
// 편집 하나가 끝날 때마다 맵 전체의 모습을 남긴다. 바뀌지 않은 블록은 앞 기록의 문자열을 그대로 함께 쓰므로,
// 블록이 많아도 기록마다 새로 드는 메모리가 적다.

const MAX_STEPS = 100;
const MERGE_MS = 1000; // 같은 칸을 이 시간 안에 이어서 바꾸면 한 단계로 묶는다

// 문자열로 비교하므로, 나중에 채워진 속성도 늘 같은 자리에 오게 맨 앞에 둔다
const DEFAULTS = {
  kind: "Part",
  shape: "Block",
  transparency: 0,
  layer: 0,
  canCollide: true,
  text: "",
  locked: false,
};

/** 값을 안 적은 것과 기본값을 적은 것을 같게 본다. 속성 칸을 건드리면 기본값이 채워지는데, 그것만으로 기록이 생기지 않게 */
const serialize = (part) =>
  JSON.stringify({
    ...DEFAULTS,
    ...part,
    kind: part.kind || DEFAULTS.kind,
    shape: part.shape || DEFAULTS.shape,
    transparency: part.transparency || DEFAULTS.transparency,
    layer: part.layer || DEFAULTS.layer,
    canCollide: part.canCollide !== false,
    text: part.text || DEFAULTS.text,
    locked: part.locked || DEFAULTS.locked,
  });

/** @returns {{ dimension: string, skyColor: string, parts: Map<string, string> }} parts 는 블록 id → JSON. 순서는 탐색기에 보이는 순서 */
function takeSnapshot(dimension, skyColor, parts, previous) {
  const snapshot = { dimension, skyColor, parts: new Map() };
  for (const part of parts) {
    const json = serialize(part);
    const before = previous?.parts.get(part.id);
    snapshot.parts.set(part.id, before === json ? before : json);
  }
  return snapshot;
}

function isSame(a, b) {
  if (a.dimension !== b.dimension || a.skyColor !== b.skyColor) return false;
  if (a.parts.size !== b.parts.size) return false;
  for (const [id, json] of a.parts) if (b.parts.get(id) !== json) return false;
  return true;
}

export class MapHistory {
  constructor(dimension, parts, skyColor) {
    this.steps = [takeSnapshot(dimension, skyColor, parts)];
    this.index = 0;
    this.lastMerge = null; // 마지막 기록의 { key, time }
  }

  get canUndo() {
    return this.index > 0;
  }

  get canRedo() {
    return this.index < this.steps.length - 1;
  }

  /**
   * 지금 맵을 기록한다. 마지막 기록과 같으면 아무것도 하지 않는다. 새로 기록하면 다시 실행할 것은 사라진다.
   * @param {string|null} mergeKey 이어지는 편집을 묶을 이름. 화살표 키를 누르고 있을 때 단계가 가득 차 옛 기록이 밀려나지 않게 한다
   */
  record(dimension, parts, mergeKey = null, skyColor) {
    const current = this.steps[this.index];
    const next = takeSnapshot(dimension, skyColor, parts, current);
    if (isSame(current, next)) return;
    const time = Date.now();
    if (
      mergeKey &&
      this.lastMerge?.key === mergeKey &&
      time - this.lastMerge.time < MERGE_MS
    ) {
      this.index--; // 마지막 단계를 새 모습으로 바꿔 넣는다
      this.steps.length = this.index + 1;
      if (isSame(this.steps[this.index], next)) {
        this.lastMerge = null; // 올렸다가 다시 내려 처음 값이 됐다
        return;
      }
    }
    this.lastMerge = mergeKey && { key: mergeKey, time };
    this.steps.splice(this.index + 1, Infinity, next);
    if (this.steps.length > MAX_STEPS + 1) this.steps.shift();
    this.index = this.steps.length - 1;
  }

  undo() {
    return this.canUndo ? this.moveTo(this.index - 1) : null;
  }

  redo() {
    return this.canRedo ? this.moveTo(this.index + 1) : null;
  }

  /** @returns 옮겨 갈 모습. ids = 전체 블록 순서, changed = 새로 그릴 블록, removed = 없앨 블록 id */
  moveTo(index) {
    const from = this.steps[this.index];
    const to = this.steps[index];
    this.index = index;
    this.lastMerge = null;
    return {
      dimension: to.dimension,
      skyColor: to.skyColor,
      ids: [...to.parts.keys()],
      changed: [...to.parts]
        .filter(([id, json]) => from.parts.get(id) !== json)
        .map(([, json]) => JSON.parse(json)),
      removed: [...from.parts.keys()].filter((id) => !to.parts.has(id)),
    };
  }
}
