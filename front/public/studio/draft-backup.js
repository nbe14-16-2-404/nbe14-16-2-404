// 저장하지 않은 편집을 이 브라우저에 보관한다. 브라우저가 갑자기 꺼지거나 로그인이 풀려 저장하지 못해도 되살릴 수 있게.
// 서버의 초안은 건드리지 않는다. 언제 보관할지는 editor.js 가 정하고, 되살릴지는 lost-draft.js 가 묻는다.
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
    this.storage = storage;
    this.locks = locks;
    this.now = now;
    this.releases = [];
    this.open();
  }

  /** 새 이름을 짓고 이 탭의 것으로 잠근다 */
  open() {
    this.key =
      this.prefix + this.now().toString(36) + Math.random().toString(36);
    this.locks?.request(this.key, () => this.hold());
  }

  /** 잡은 잠금을 release 할 때까지 놓지 않는다 */
  hold() {
    return new Promise((resolve) => this.releases.push(resolve));
  }

  /**
   * 화면을 떠날 때. 브라우저에 맡기면 같은 탭에서 다시 열 때까지 잠금이 남아 있기도 해서,
   * 방금 떠난 편집을 다른 탭이 고치는 중으로 보고 되살릴지 묻지 않는다.
   */
  release() {
    for (const resolve of this.releases) resolve();
    this.releases = [];
  }

  /**
   * 떠났던 화면이 뒤로 가기로 그대로 살아났을 때. 놓았던 잠금을 다시 잡는다.
   * 그사이 다른 탭이 이 편집을 넘겨받았으면 그 보관본을 건드리지 않게 새 이름을 쓴다
   */
  async resume() {
    if (!(await this.claim(this.key))) this.open();
  }

  /**
   * @param {object} content 편집 내용
   * @param baseSavedAt 고치기 시작한 초안의 저장 시각
   * @returns 보관했는지
   */
  write(content, baseSavedAt) {
    try {
      this.storage.setItem(
        this.key,
        JSON.stringify({ at: this.now(), baseSavedAt, content }),
      );
      return true;
    } catch {
      // 저장 공간이 가득 찼다. 앞서 보관한 것이 남아 있으므로 그대로 둔다
      return false;
    }
  }

  /** 서버에 저장했을 때 */
  clear() {
    this.storage.removeItem(this.key);
  }

  /** 주인 탭이 사라진 편집 가운데 가장 최근 것 { key, at, baseSavedAt, content }. 없으면 null. olderCount 는 그보다 오래된 것의 수 */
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
    if (!lost.length) return null;
    const [latest] = lost.sort((a, b) => b.at - a.at);
    return { ...latest, olderCount: lost.length - 1 };
  }

  /**
   * 찾은 편집을 화면에 되살리고, 그 보관본을 이 탭의 것으로 넘겨받는다.
   * 새로 보관하고 지우면 잠시 두 벌이 필요해, 저장 공간이 모자랄 때 하나뿐인 보관본을 잃을 수 있다.
   * @param saver DraftSaver
   * @param show 편집 내용을 화면에 넣는 함수
   */
  async restore(lost, saver, show) {
    show(lost.content);
    // 그때 고치기 시작한 초안을 그대로 이어받는다. 그 뒤에 다른 곳에서 저장했으면 저장할 때 서버가 알려 준다
    saver.savedAt = lost.baseSavedAt;
    if (await this.claim(lost.key)) this.key = lost.key;
  }

  async discard(lost) {
    if (await this.claim(lost.key)) this.remove(lost.key);
  }

  /** 주인 없는 보관본의 주인이 된다. 묻는 사이에 다른 탭이 먼저 되살렸으면 false */
  claim(key) {
    if (!this.locks) return true;
    return new Promise((resolve) => {
      this.locks.request(key, { ifAvailable: true }, (lock) => {
        resolve(lock !== null);
        return lock && this.hold();
      });
    });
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
