// 초안 방에 플레이어로 잠깐 들어가 스크립트가 남긴 것을 모은다. 브라우저의 테스트 플레이와 같은 길을 쓴다.
import { PlatformError } from "./platform.js";

const MAX_LINES = 100;
const CONNECT_TIMEOUT_MS = 15_000;

/** 같은 글은 한 줄로 세고, 종류가 너무 많으면 버린다 */
class Lines {
  #counts = new Map();
  dropped = 0;

  add(text) {
    const count = this.#counts.get(text);
    if (!count && this.#counts.size >= MAX_LINES) this.dropped++;
    else this.#counts.set(text, (count ?? 0) + 1);
  }

  toJSON() {
    return [...this.#counts].map(([text, count]) =>
      count === 1 ? text : `${text} (${count}번)`,
    );
  }
}

/** 초안을 seconds 초 동안 실행한다. 캐릭터는 시작 지점에 가만히 서 있는다 */
export async function testPlay(platform, gameId, seconds) {
  const { ticket } = await platform.call("POST", "/api/v1/ws-tickets", {
    gameAppId: gameId,
    draft: true,
  });
  const url = new URL("/ws/play", platform.apiUrl);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  url.searchParams.set("ticket", ticket);

  // 따로 모아서, print 가 아무리 많아도 오류가 밀려나지 않게 한다
  const errors = new Lines();
  const prints = new Lines();
  const messages = new Lines();
  let entered = null;
  let scriptStopped = false;
  let screenText = "";
  let closedReason = null;

  const socket = new WebSocket(url);
  await new Promise((resolve, reject) => {
    let timer = setTimeout(
      () => reject(new PlatformError("테스트 플레이 방이 열리지 않습니다")),
      CONNECT_TIMEOUT_MS,
    );
    socket.onmessage = ({ data }) => {
      const msg = JSON.parse(data);
      if (msg.t === "init" && !entered) {
        entered = msg;
        scriptStopped = msg.scriptStopped;
        clearTimeout(timer);
        timer = setTimeout(resolve, seconds * 1000);
      } else if (msg.t === "log")
        (msg.level === "error" ? errors : prints).add(msg.text);
      else if (msg.t === "msg") messages.add(msg.text);
      else if (msg.t === "screenText") screenText = msg.text;
      else if (msg.t === "scriptStopped") scriptStopped = true;
    };
    // 연결하지 못했을 때도 error 다음에 close 가 온다
    socket.onerror = () => {};
    socket.onclose = ({ code, reason }) => {
      clearTimeout(timer);
      closedReason = reason || `연결이 끊겼습니다 (${code})`;
      if (entered) resolve();
      else
        reject(
          new PlatformError(
            `테스트 플레이 방에 들어가지 못했습니다: ${closedReason}`,
          ),
        );
    };
  }).finally(() => {
    socket.onclose = null;
    socket.close();
  });

  const dropped = errors.dropped + prints.dropped + messages.dropped;
  return {
    scriptStopped,
    errors,
    prints,
    messages,
    ...(screenText && { screenText }),
    ...(dropped && { dropped }),
    ...(closedReason && { closedEarly: closedReason }),
    // 먼저 열린 방에 들어가면 시작할 때의 로그는 먼저 온 사람에게 이미 갔다
    ...(entered.players.length > 1 && {
      warning:
        "이미 테스트 플레이 중인 방에 들어가 시작할 때의 로그와 오류는 빠졌을 수 있습니다. 브라우저의 테스트 플레이를 닫고 다시 실행하면 모두 볼 수 있습니다",
    }),
  };
}
