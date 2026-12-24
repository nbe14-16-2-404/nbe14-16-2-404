// 상자 캐릭터를 세종 마스코트로 바꾸고, 움직임에 맞는 동작을 재생한다.
// 모델(models/sejong.glb)은 Blender로 만들었다. 키 4칸, 앞은 -z, 동작은 Idle·Walk·Jump 세 가지다.
import * as THREE from "three";
import { GLTFLoader } from "three/addons/loaders/GLTFLoader.js";
import { clone } from "three/addons/utils/SkeletonUtils.js";

const MODEL_URL = "/studio/models/sejong.glb";
const FADE_SECONDS = 0.15; // 동작이 바뀔 때 섞는 시간. 없으면 자세가 뚝 끊긴다
const WALK_CLIP_SPEED = 8; // 걷기 동작을 1배속으로 재생할 이동 속도(칸/초)

let loading = null;
let loaded = null; // 다 받은 모델. releaseMascot 이 쓴다

/** 모델 파일을 한 번만 받아서 모든 캐릭터가 함께 쓴다. 실패하면 다음에 다시 받는다 */
function loadMascot() {
  loading ??= new GLTFLoader()
    .loadAsync(MODEL_URL)
    .then((gltf) => {
      // clone()은 모양을 나눠 쓴다. 한 명이 나갈 때 지우지 않게 표시해 둔다 (disposeAvatar)
      gltf.scene.traverse((o) => {
        if (o.isMesh) o.geometry.userData.shared = true;
      });
      loaded = gltf;
      return gltf;
    })
    .catch((error) => {
      loading = null;
      throw error;
    });
  return loading;
}

/**
 * 함께 쓰던 모양의 그래픽 메모리를 돌려준다. 게임 화면을 닫을 때 부른다.
 * 받은 모델은 그대로 있어서, 다음 게임에서는 다시 받지 않고 그래픽 카드에만 새로 올린다.
 */
export function releaseMascot() {
  loaded?.scene.traverse((o) => {
    if (o.isMesh) o.geometry.dispose();
  });
}

/**
 * createAvatar 로 만든 상자 캐릭터를 마스코트로 바꾼다.
 * 받는 동안과 받지 못했을 때는 상자가 그대로 보여서 게임이 멈추지 않는다.
 */
export async function attachMascot(avatar) {
  let gltf;
  try {
    gltf = await loadMascot();
  } catch (error) {
    console.warn("마스코트를 불러오지 못해 기본 캐릭터를 쓴다", error);
    return;
  }
  // 받는 사이에 나간 플레이어다
  if (!avatar.parent) return;

  // 일반 clone()은 뼈대를 원본과 함께 써서, 한 명이 걸으면 모두 걷는다
  const model = clone(gltf.scene);
  const { figure, body, transparency } = avatar.userData;
  const color = body.material.color.clone(); // 받는 사이에 바뀐 색도 이어받는다
  model.traverse((o) => {
    if (!o.isMesh) return;
    // 재질을 함께 쓰면 한 명의 색과 투명도가 모두에게 번진다
    o.material = o.material.clone();
    if (transparency === 0) return;
    o.material.transparent = true;
    o.material.opacity = 1 - transparency;
    o.material.depthWrite = transparency < 0.5;
  });

  for (const box of [...figure.children]) {
    figure.remove(box);
    box.geometry.dispose();
    box.material.dispose();
  }
  figure.add(model);

  // setAvatarColor 가 이 메시의 색을 바꾼다. 그래서 곤룡포가 플레이어의 색이 된다
  const robe = model.getObjectByName("SejongRobe");
  robe.material.color.copy(color);
  avatar.userData.body = robe;

  const mixer = new THREE.AnimationMixer(model);
  const actions = {};
  for (const clip of gltf.animations)
    actions[clip.name] = mixer.clipAction(clip);
  actions.Jump.setLoop(THREE.LoopOnce);
  actions.Jump.clampWhenFinished = true; // 착지할 때까지 마지막 자세로 있는다
  actions.Idle.play();
  avatar.userData.motion = { mixer, actions, current: "Idle" };
}

/**
 * 움직임에 맞는 동작을 골라 dt(초)만큼 재생한다. 매 프레임 부른다.
 * @param speed 수평 속도(칸/초)
 * @param grounded 발이 땅에 닿아 있는지
 */
export function animateMascot(avatar, speed, grounded, dt) {
  const motion = avatar.userData.motion;
  if (!motion) return; // 아직 상자 캐릭터다
  const next = !grounded ? "Jump" : speed > 0.5 ? "Walk" : "Idle";
  if (next !== motion.current) {
    motion.actions[motion.current].fadeOut(FADE_SECONDS);
    motion.actions[next].reset().fadeIn(FADE_SECONDS).play();
    motion.current = next;
  }
  // 빨리 달리면 발도 빨리 움직인다
  motion.actions.Walk.timeScale = THREE.MathUtils.clamp(
    speed / WALK_CLIP_SPEED,
    0.8,
    2,
  );
  motion.mixer.update(dt);
}
