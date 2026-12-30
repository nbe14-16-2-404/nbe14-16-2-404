/**
 * 같은 key의 요청이 진행 중이면 새로 보내지 않고 그 결과를 함께 기다리게 하는 함수를 만든다.
 * API 클라이언트와 떼어 두어 Node에서 바로 테스트한다. (tests/wallet/shareInFlight.test.mjs)
 */
export function shareInFlight<T>() {
  const running = new Map<string, Promise<T>>();

  return (key: string, send: () => Promise<T>): Promise<T> => {
    const current = running.get(key);
    if (current) return current;

    // 성공하든 실패하든 끝나면 지운다. 남겨 두면 "다시 확인"을 눌러도 예전 실패가 돌아온다.
    const request = send().finally(() => running.delete(key));

    running.set(key, request);
    return request;
  };
}
