"use client";

import { useEffect, useRef } from "react";

// 게임 에디터와 같은 엔진(public/studio/engine.js)을 쓴다. 3D를 고른 사람만 받도록 화면에 그릴 때 불러온다.
type Engine = typeof import("../../../../public/studio/engine.js");
type SceneView = InstanceType<Engine["SceneView"]>;

type Props = {
  // 마지막으로 낸 단어. 아직 없으면 null이고, 그쪽 말풍선을 띄우지 않는다.
  userWord: string | null;
  botWord: string | null;
  // 이 기기에서 3D를 그릴 수 없을 때(WebGL 미지원, 엔진 파일을 받지 못함) 부른다. 대전 화면은 2D로 돌아간다.
  onUnavailable: () => void;
};

type Side = "user" | "bot";

// 사용자는 왼쪽, 봇은 오른쪽에 서서 서로 마주 본다.
// 아바타는 얼굴이 -z 쪽이라, y축으로 돌려 사용자는 +x(봇 쪽), 봇은 -x(사용자 쪽)를 보게 한다.
const SIDES: Record<
  Side,
  { x: number; color: string; name: string; rotation: number }
> = {
  user: { x: -6, color: "#4c8bf5", name: "나", rotation: -Math.PI / 2 },
  bot: { x: 6, color: "#f59f4c", name: "봇", rotation: Math.PI / 2 },
};

// 아바타 중심 높이. 엔진의 캐릭터는 키가 4라서, 중심을 2에 두면 발이 땅(y=0)에 닿는다.
const AVATAR_Y = 2;
// 말풍선 높이. 머리 위 이름표보다 위에 띄운다.
const BUBBLE_Y = 7.6;
// 새 단어가 나오면 말풍선을 잠깐 키웠다가 줄인다(ms).
const POP_MILLIS = 250;

const bubbleId = (side: Side) => `bubble-${side}`;

// 말풍선 가로 길이. 글자 수에 맞추되, 너무 짧거나 길지 않게 자른다. 글자 크기는 엔진이 칸에 맞춰 줄인다.
const bubbleWidth = (word: string) =>
  Math.min(14, Math.max(5, word.length * 1.6 + 2));

/** 말풍선을 단어로 바꾸거나, 단어가 없으면 지운다. */
function applyBubble(view: SceneView, side: Side, word: string | null) {
  if (!word) {
    view.removePart(bubbleId(side));
    return;
  }

  view.upsertPart({
    id: bubbleId(side),
    position: [SIDES[side].x, BUBBLE_Y, 0],
    size: [bubbleWidth(word), 2.6, 0.3],
    color: "#ffffff",
    text: word,
  });
}

// three.js 객체를 지울 때 GPU 메모리를 돌려주기 위해 필요한 모양만 적는다.
type Disposable = { dispose(): void; map?: { dispose(): void } | null };
type SceneObject = {
  geometry?: Disposable;
  material?: Disposable | Disposable[];
};

/**
 * ③ 봇 대전 화면의 3D 장면. 사용자와 봇이 마주 서고, 마지막으로 낸 단어가 머리 위 말풍선으로 뜬다.
 * 화면에 보여 주기만 한다. 단어 제출, 타이머, 거절 사유, 기권은 대전 화면(GamePage)의 기존 코드가 그대로 맡는다.
 */
export default function BattleScene3D({
  userWord,
  botWord,
  onUnavailable,
}: Props) {
  const containerRef = useRef<HTMLDivElement>(null);
  // 엔진을 불러와 장면을 만든 뒤에 채운다. 불러오는 동안에는 null
  const viewRef = useRef<SceneView | null>(null);
  // 장면이 만들어지기 전에 들어온 단어도 그릴 수 있게 마지막 단어를 들고 있는다.
  const wordsRef = useRef<Record<Side, string | null>>({
    user: null,
    bot: null,
  });
  // 말풍선을 키운 시각. 새 단어가 나올 때마다 바꾼다.
  const popAtRef = useRef<Record<Side, number>>({ user: 0, bot: 0 });
  const onUnavailableRef = useRef(onUnavailable);

  useEffect(() => {
    onUnavailableRef.current = onUnavailable;
  }, [onUnavailable]);

  // 장면 만들기와 정리. 화면에 처음 그릴 때 한 번만 만든다.
  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;

    let disposed = false;
    let frame = 0;
    let view: SceneView | null = null;
    const avatars: Record<Side, { position: { y: number } } | null> = {
      user: null,
      bot: null,
    };

    import("../../../../public/studio/engine.js")
      .then(({ SceneView, createAvatar }) => {
        if (disposed) return;

        try {
          view = new SceneView(container, { background: "#dff1ff" });
        } catch {
          // WebGL을 쓸 수 없는 기기면 three.js가 장면을 만들다 예외를 던진다.
          onUnavailableRef.current();
          return;
        }
        const scene = view;

        // 두 사람이 서 있는 땅
        scene.upsertPart({
          id: "ground",
          position: [0, -0.5, 0],
          size: [30, 1, 14],
          color: "#8fd18f",
        });

        for (const side of ["user", "bot"] as const) {
          const avatar = createAvatar(SIDES[side].name, SIDES[side].color);
          avatar.position.set(SIDES[side].x, AVATAR_Y, 0);
          avatar.rotation.y = SIDES[side].rotation;
          scene.scene.add(avatar);
          avatars[side] = avatar;
          applyBubble(scene, side, wordsRef.current[side]);
        }

        // 두 사람과 말풍선이 한 화면에 들어오게, 정면 조금 위에서 내려다본다.
        scene.persp.position.set(0, 7, 24);
        scene.persp.lookAt(0, 4, 0);

        viewRef.current = scene;

        const draw = (time: number) => {
          for (const side of ["user", "bot"] as const) {
            // 서 있는 동안 살짝 위아래로 흔들어, 멈춘 그림이 아니라는 것을 보여 준다.
            const avatar = avatars[side];
            if (avatar)
              avatar.position.y =
                AVATAR_Y +
                Math.sin(time / 400 + (side === "bot" ? 1.5 : 0)) * 0.15;

            // 새 단어가 나온 직후에는 말풍선을 조금 크게 그렸다가 원래 크기로 줄인다.
            const mesh = scene.meshes.get(bubbleId(side));
            const part = scene.parts.get(bubbleId(side));
            if (mesh && part) {
              const left =
                1 - (performance.now() - popAtRef.current[side]) / POP_MILLIS;
              const k = 1 + 0.2 * Math.max(0, left);
              mesh.scale.set(part.size[0] * k, part.size[1] * k, part.size[2]);
            }
          }
          scene.render();
          frame = requestAnimationFrame(draw);
        };
        frame = requestAnimationFrame(draw);
      })
      .catch(() => {
        // 엔진 파일을 받지 못하면(네트워크 오류 등) 3D를 포기하고 2D로 돌아간다.
        if (!disposed) onUnavailableRef.current();
      });

    return () => {
      disposed = true;
      cancelAnimationFrame(frame);
      viewRef.current = null;
      if (!view) return;

      // 2D로 바꾸거나 화면을 떠날 때, 만든 3D 객체와 WebGL 화면을 모두 돌려준다.
      // 그러지 않으면 3D/2D를 여러 번 바꿀 때 브라우저의 WebGL 한도에 걸린다.
      view.clearParts();
      view.scene.traverse((object: SceneObject) => {
        object.geometry?.dispose();
        const materials = Array.isArray(object.material)
          ? object.material
          : object.material
            ? [object.material]
            : [];
        for (const material of materials) {
          material.map?.dispose();
          material.dispose();
        }
      });
      view.renderer.dispose();
      view.renderer.forceContextLoss();
      view.renderer.domElement.remove();
    };
  }, []);

  // 단어가 바뀌면 말풍선을 바꾼다. 장면이 아직 없으면 만들 때 wordsRef에서 꺼내 그린다.
  useEffect(() => {
    const now = performance.now();
    const next: Record<Side, string | null> = { user: userWord, bot: botWord };

    for (const side of ["user", "bot"] as const) {
      if (wordsRef.current[side] === next[side]) continue;
      wordsRef.current[side] = next[side];
      popAtRef.current[side] = now;
      if (viewRef.current) applyBubble(viewRef.current, side, next[side]);
    }
  }, [userWord, botWord]);

  // 장면은 보여 주기만 하므로 화면 낭독기에는 숨긴다. 같은 내용이 아래 단어 목록에 글자로 있다.
  return (
    <div
      ref={containerRef}
      aria-hidden="true"
      className="h-56 w-full shrink-0 overflow-hidden rounded border"
    />
  );
}
