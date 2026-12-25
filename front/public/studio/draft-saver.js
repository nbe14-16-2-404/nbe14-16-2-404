// 초안을 서버에 저장하고 발행하는 순서와, 다른 곳에서 먼저 저장했을 때의 처리. 화면(DOM)을 모르게 editor.js 에서 떼어 놓았다.

export class DraftSaver {
  running = null; // 진행 중인 저장 { edits, result }
  next = null; // 그 저장이 끝나면 시작할 저장
  isUnknown = false; // 앞의 저장이 됐는지 알 수 없는지 (응답을 받지 못했다)

  /**
   * @param savedAt 이 에디터가 불러온 초안의 저장 시각. 저장하면 새 시각으로 바뀐다
   * @param api saveDraft, getDraft, publish
   * @param confirm 덮어쓸지 묻는 함수
   * @param getEdits 지금까지 고친 횟수를 주는 함수
   * @param saveNow 지금 화면의 내용을 send 로 한 번 저장하고 저장한 초안을 주는 함수. 실패하면 null
   */
  constructor({ savedAt, api, confirm, getEdits, saveNow }) {
    Object.assign(this, { savedAt, api, confirm, getEdits, saveNow });
  }

  /**
   * 저장은 한 번에 하나만 보낸다. 겹쳐 보내면 뒤의 요청이 옛 savedAt을 들고 가 자기 저장과 부딪친다.
   * 저장하는 동안 고친 것이 없으면 새로 저장하지 않고 그 결과를 함께 쓴다.
   * @returns saveNow 의 결과
   */
  save() {
    if (!this.running) {
      const result = this.saveNow().finally(() => (this.running = null));
      this.running = { edits: this.getEdits(), result };
      return result;
    }
    if (this.running.edits === this.getEdits()) return this.running.result;
    this.next ??= this.running.result
      .catch(() => {}) // 앞의 저장이 실패해도 다음 저장은 되게
      .then(() => {
        this.next = null;
        return this.save();
      });
    return this.next;
  }

  /**
   * 저장하고, 방금 저장한 그 초안만 발행한다. 그사이 다른 곳에서 저장했으면 보지 못한 내용이 공개되기 때문이다.
   * @returns 발행 api 의 결과. 저장하지 못했으면 null, 스크립트 문법 오류로 발행하지 않았으면 { scriptError }
   */
  async saveAndPublish() {
    const draft = await this.save();
    if (!draft) return null;
    if (draft.scriptError) return { scriptError: draft.scriptError };
    return this.api.publish(draft.savedAt);
  }

  /**
   * 초안을 보낸다. 다른 곳에서 먼저 저장했으면 덮어쓸지 묻는다.
   * @returns api 의 결과. 덮어쓰지 않기로 했으면 { cancelled: true }
   */
  async send(body) {
    let baseSavedAt = this.savedAt;
    for (;;) {
      const r = await this.api.saveDraft({ ...body, baseSavedAt });
      if (r.error?.resultCode !== "409-11") {
        if (r.data) {
          this.savedAt = r.data.savedAt;
          this.isUnknown = false;
        } else if (["500-0", "503-0"].includes(r.error.resultCode)) {
          // 서버가 답한 오류가 아니라(api.js) 저장됐는지 알 수 없다. 다음에 성공할 때까지 기억한다
          this.isUnknown = true;
        }
        return r;
      }
      // 묻기 전에 받아 둔 초안만 덮어쓴다. 묻는 동안 또 저장됐으면 다시 409-11이 와서 다시 묻는다
      const latest = await this.api.getDraft();
      if (latest.error) return latest;
      if (!this.confirm(conflictMessage(this.isUnknown)))
        return { cancelled: true };
      baseSavedAt = latest.data.savedAt;
    }
  }
}

const conflictMessage = (isUnknown) =>
  (isUnknown
    ? "조금 전 저장의 결과를 받지 못했습니다. 그때 저장됐거나, 다른 탭이나 다른 컴퓨터에서 먼저 저장된 내용이 있습니다.\n"
    : "이 게임이 다른 탭이나 다른 컴퓨터에서 먼저 저장됐습니다.\n") +
  "지금 화면의 내용으로 덮어쓸까요? 저장돼 있던 내용은 사라집니다.\n\n" +
  "취소하면 저장하지 않습니다. 저장돼 있던 내용은 이 게임을 새 탭에서 열면 볼 수 있습니다.";
