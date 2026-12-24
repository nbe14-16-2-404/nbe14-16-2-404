/** 봇의 얼굴. 봇이 낸 단어 앞에 붙여, 내가 낸 단어와 구분한다. */
export default function BotFace() {
  return (
    <img
      src="/brand/sejong-face.png"
      alt="세종 봇"
      width={76}
      height={96}
      className="inline-block h-7 w-auto shrink-0"
    />
  );
}
