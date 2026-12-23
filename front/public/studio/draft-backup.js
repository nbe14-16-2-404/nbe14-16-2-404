// 저장하지 않은 편집을 이 브라우저에 보관한다. 브라우저가 갑자기 꺼지거나 로그인이 풀려 저장하지 못해도 되살릴 수 있게.
// 서버의 초안은 건드리지 않는다. 언제 보관하고 되살릴지는 editor.js 가 정한다.
//
// 같은 게임을 탭 여러 개로 열 수 있으므로 탭마다 따로 보관한다.
// 열려 있는 탭은 자기 보관 이름으로 잠금(Web Locks)을 잡고 있다. 탭이 닫히거나 꺼지면 브라우저가 잠금을 풀어 주므로,
// 잠기지 않은 것만 "주인이 사라진 편집"으로 본다. 그래서 다른 탭에서 지금 고치고 있는 것을 되살리겠다고 묻지 않는다.

const PREFIX = "studio-draft-backup:";
const MAX_AGE_MS = 30 * 24 * 60 * 60 * 1000; // 되살리지도 버리지도 않은 것을 지우는 때

export class DraftBackup {
  /** @param storage, locks 테스트에서 바꿔 넣는다 */
  constructor(
    gameId,
    { storage = localStorage, locks = navigator.locks, now = Date.now } = {},
  ) {
    this.prefix = `${PREFIX}${gameId}:`;
    this.key = this.prefix + now().toString(36) + Math.random().toString(36);
    this.storage = storage;
    this.locks = locks;
    this.now = now;
    // 탭이 열려 있는 동안 놓지 않는다
    locks?.request(this.key, () => new Promise(() => {}));
  }

  /** @param {object} content 편집 내용. @param baseSavedAt 고치기 시작한 초안의 저장 시각 */
  write(content, baseSavedAt) {
    try {
      this.storage.setItem(
        this.key,
        JSON.stringify({ at: this.now(), baseSavedAt, content }),
      );
    } catch {
      // 저장 공간이 가득 찼다. 앞서 보관한 것이 남아 있으므로 그대로 둔다
    }
  }

  /** 서버에 저장했을 때 */
  clear() {
    this.storage.removeItem(this.key);
  }

  /** 주인 탭이 사라진 편집 가운데 가장 최근 것 { key, at, baseSavedAt, content }. 없으면 null */
  async findLost() {
    const held = new Set(
      (await this.locks?.query())?.held.map((lock) => lock.name),
    );
    const lost = [];
    for (const key of Object.keys(this.storage)) {
      if (!key.startsWith(PREFIX) || held.has(key)) continue;
      const backup = this.read(key);
      if (!backup || this.now() - backup.at > MAX_AGE_MS) this.remove(key);
      else if (key.startsWith(this.prefix)) lost.push({ ...backup, key });
    }
    return lost.sort((a, b) => b.at - a.at)[0] ?? null;
  }

  read(key) {
    try {
      return JSON.parse(this.storage.getItem(key));
    } catch {
      return null;
    }
  }

  remove(key) {
    this.storage.removeItem(key);
  }
}
