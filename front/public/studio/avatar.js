// 캐릭터의 모습: 상자 캐릭터, 이름표, 말풍선. 마스코트로 바꾸고 움직이는 것은 mascot.js 가 한다.
import * as THREE from "three";

import { PLAYER_HALF } from "./physics.js";

/** 자기 화면에서 자기 캐릭터가 가장 투명할 때의 값. 아예 안 보이면 조작할 수 없다 */
const MAX_OWN_TRANSPARENCY = 0.7;

/**
 * 서버가 준 투명도를 이 화면에 얼마로 보일지
 * @param isMine 이 화면을 보는 사람의 캐릭터인지
 */
export const shownTransparency = (transparency, isMine) =>
  isMine ? Math.min(MAX_OWN_TRANSPARENCY, transparency) : transparency;

/** 캐릭터 모양: 몸통 상자 + 머리 위 이름표 */
export function createAvatar(name, color) {
  const group = new THREE.Group();
  const body = new THREE.Mesh(
    new THREE.BoxGeometry(
      PLAYER_HALF[0] * 2,
      PLAYER_HALF[1] * 2 - 1.2,
      PLAYER_HALF[2] * 2,
    ),
    new THREE.MeshStandardMaterial({ color, roughness: 0.6 }),
  );
  body.position.y = -0.6;
  const head = new THREE.Mesh(
    new THREE.BoxGeometry(1.2, 1.2, 1.2),
    new THREE.MeshStandardMaterial({ color: "#ffd8a8" }),
  );
  head.position.y = PLAYER_HALF[1] - 0.6;
  const face = new THREE.Mesh(
    new THREE.BoxGeometry(0.8, 0.2, 0.05),
    new THREE.MeshBasicMaterial({ color: "#333333" }),
  );
  face.position.set(0, PLAYER_HALF[1] - 0.5, -0.62); // -z 쪽이 앞
  // 이름표는 커지지 않게, 몸만 따로 묶는다
  const figure = new THREE.Group();
  figure.add(body, head, face);
  group.add(figure);
  group.userData.body = body;
  group.userData.figure = figure;
  group.userData.transparency = 0;
  addAboveHead(group, makeLabel(name), 1.2);
  return group;
}

/** 머리 위로 gap 만큼 띄워 붙인다. 캐릭터의 크기가 바뀌면 setAvatarScale 이 함께 옮긴다 */
function addAboveHead(avatar, sprite, gap) {
  sprite.userData.gap = gap;
  sprite.position.y = PLAYER_HALF[1] * avatar.userData.figure.scale.y + gap;
  avatar.add(sprite);
}

/** 캐릭터의 크기(배)를 바꾼다. 이름표와 말풍선은 크기는 그대로 두고 머리 위로 옮긴다 */
export function setAvatarScale(avatar, scale) {
  avatar.userData.figure.scale.setScalar(scale);
  for (const child of avatar.children)
    if (child.isSprite)
      child.position.y = PLAYER_HALF[1] * scale + child.userData.gap;
}

export function setAvatarColor(avatar, color) {
  avatar.userData.body.material.color.set(color);
}

/** 캐릭터와 이름표, 떠 있는 말풍선을 함께 투명하게 한다. 0이면 보이고 1이면 안 보인다 */
export function setAvatarTransparency(avatar, transparency) {
  avatar.userData.transparency = transparency;
  avatar.visible = transparency < 1;
  avatar.traverse((o) => {
    if (o.material) fadeMaterial(o.material, transparency);
  });
}

function fadeMaterial(material, transparency) {
  material.opacity = 1 - transparency;
  // 이름표와 말풍선은 원래 투명한 그림이라 opacity 만 바꾼다
  if (material.isSpriteMaterial) return;
  const transparent = transparency > 0;
  // 불투명한 재질의 셰이더는 opacity 를 무시한다. 바뀔 때 셰이더를 다시 고르게 해야 한다
  if (material.transparent !== transparent) material.needsUpdate = true;
  material.transparent = transparent;
  material.depthWrite = transparency < 0.5;
}

/**
 * 나간 플레이어의 캐릭터가 쓰던 그래픽 메모리를 돌려준다.
 * 여러 캐릭터가 함께 쓰는 모양(userData.shared)은 남은 사람이 쓰고 있으므로 두고 간다
 */
export function disposeAvatar(avatar) {
  avatar.traverse((o) => {
    if (!o.geometry?.userData.shared) o.geometry?.dispose();
    o.skeleton?.dispose(); // 뼈대는 캐릭터마다 따로 만든다
    o.material?.map?.dispose();
    o.material?.dispose();
  });
}

function makeLabel(text) {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 64;
  const ctx = canvas.getContext("2d");
  ctx.font = "bold 30px sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.lineWidth = 6;
  ctx.strokeStyle = "rgba(0,0,0,0.6)";
  ctx.strokeText(text, 128, 32);
  ctx.fillStyle = "#ffffff";
  ctx.fillText(text, 128, 32);
  const sprite = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: new THREE.CanvasTexture(canvas),
      depthTest: false,
    }),
  );
  sprite.scale.set(6, 1.5, 1);
  sprite.renderOrder = 10;
  return sprite;
}

const BUBBLE_FONT = 32; // 말풍선 그림의 글자 크기(px)
const BUBBLE_WIDTH = 480; // 한 줄의 가장 긴 폭(px)
const BUBBLE_LINES = 3;

/** 캐릭터의 머리 위에 말풍선을 띄운다. 캐릭터가 투명하면 말풍선도 그만큼 투명하다 */
export function addBubble(avatar, text) {
  const sprite = createBubble(text);
  fadeMaterial(sprite.material, avatar.userData.transparency);
  addAboveHead(avatar, sprite, 2);
  return sprite;
}

/** 머리 위에 띄울 말풍선. 이름표 바로 위에 놓고, 긴 글은 줄을 바꾼다. 넘치면 "…"로 줄인다 */
function createBubble(text) {
  const canvas = document.createElement("canvas");
  const ctx = canvas.getContext("2d");
  const font = `${BUBBLE_FONT}px -apple-system, "Apple SD Gothic Neo", sans-serif`;
  ctx.font = font;
  const width = (line) => ctx.measureText(line).width;
  const lines = wrapText(text, BUBBLE_LINES, (l) => width(l) <= BUBBLE_WIDTH);

  const pad = 20;
  const lineH = BUBBLE_FONT * 1.3;
  canvas.width = Math.ceil(Math.max(...lines.map(width))) + pad * 2;
  canvas.height = Math.ceil(lineH * lines.length) + pad * 2;
  // 캔버스 크기를 바꾸면 글꼴 설정이 처음으로 돌아간다
  ctx.font = font;
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillStyle = "rgba(255,255,255,0.95)";
  ctx.beginPath();
  ctx.roundRect(0, 0, canvas.width, canvas.height, pad);
  ctx.fill();
  ctx.fillStyle = "#111111";
  lines.forEach((line, i) =>
    ctx.fillText(line, canvas.width / 2, pad + lineH * (i + 0.5)),
  );

  const map = new THREE.CanvasTexture(canvas);
  map.colorSpace = THREE.SRGBColorSpace;
  const sprite = new THREE.Sprite(
    new THREE.SpriteMaterial({ map, depthTest: false }),
  );
  sprite.scale.set(canvas.width / 45, canvas.height / 45, 1);
  sprite.center.set(0.5, 0); // 줄이 늘면 위로 커진다
  sprite.renderOrder = 11;
  return sprite;
}

// 국기나 가족 이모지는 코드 여러 개가 모여 한 글자로 보인다. 눈에 보이는 글자 단위로 나눠야 중간에서 잘리지 않는다.
// Intl.Segmenter가 없는 옛 브라우저에서도 화면은 열리게, 없으면 코드 단위로 나눈다.
const segmenter =
  Intl.Segmenter && new Intl.Segmenter("ko", { granularity: "grapheme" });
const splitChars = (text) =>
  segmenter ? Array.from(segmenter.segment(text), (s) => s.segment) : [...text];

/** 폭에 맞게 줄을 나눈다. 띄어쓰기에서 나누고, 한 단어가 한 줄보다 길면 글자에서 나눈다 */
export function wrapText(text, maxLines, fits) {
  const lines = [];
  let line = "";
  for (const word of text.split(/(?<= )/)) {
    if (line && !fits((line + word).trimEnd())) {
      lines.push(line.trimEnd());
      line = "";
    }
    for (const char of splitChars(word)) {
      if (line && !fits((line + char).trimEnd())) {
        lines.push(line);
        line = "";
      }
      line += char;
    }
  }
  lines.push(line.trimEnd());
  if (lines.length <= maxLines) return lines;

  const last = splitChars(lines[maxLines - 1]);
  while (last.length && !fits(last.join("") + "…")) last.pop();
  return [...lines.slice(0, maxLines - 1), last.join("") + "…"];
}
