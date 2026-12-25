// 블록 복사·붙여넣기에서 클립보드에 담긴 값을 다루는 부분. 화면(DOM)과 Three.js 를 모르는 부분이라 editor.js 에서 떼어 놓았다.
import { copyDistance } from "./multi-edit.js";
import {
  MAX_POSITION,
  clamp,
  clampLayer,
  clampPosition,
  clampSize,
} from "./part-limits.js";

/** 클립보드에 담는 형식의 이름. 글자(text/plain)로 담지 않아서 다른 입력칸에 붙여 넣어도 JSON 이 나오지 않는다 */
export const PARTS_TYPE = "application/x-studio-parts";
export const MAX_PARTS = 2000; // 서버의 Place.MAX_PARTS
const MAX_CHARS = 3_000_000; // 블록을 한도까지 복사해도 넘지 않는 크기

const round = (v) => Math.round(v * 100) / 100;
export const isVector = (v) =>
  Array.isArray(v) && v.length === 3 && v.every(Number.isFinite);

export const isColor = (v) =>
  typeof v === "string" && /^#[0-9a-f]{6}$/i.test(v);

/** 아는 값만 골라 서버(Part.normalize)와 같은 범위로 맞춘다. id 는 붙여 넣을 때 새로 매기고, 바로 자리를 잡을 수 있게 잠금은 푼다 */
export function cleanPart(part) {
  const { name, kind, shape, position, size, color } = part;
  const { transparency, layer, canCollide, text } = part;
  return {
    name:
      (typeof name === "string" && name.trim() && name.slice(0, 50)) || "Part",
    kind: kind === "Spawn" ? "Spawn" : "Part",
    shape: ["Ball", "Cylinder"].includes(shape) ? shape : "Block",
    position: position.map(clampPosition),
    size: size.map(clampSize),
    color: isColor(color) ? color : "#a3a3a3",
    transparency: Number.isFinite(transparency) ? clamp(transparency, 0, 1) : 0,
    layer: Number.isFinite(layer) ? clampLayer(layer) : 0,
    canCollide: canCollide !== false,
    text: typeof text === "string" ? text.slice(0, 80) : "",
  };
}

/**
 * 클립보드에서 읽은 글을 블록 목록으로 바꾼다. 다른 페이지가 넣은 값일 수도 있어 그대로 믿지 않는다.
 * @returns 우리가 복사한 블록이 아니면 null
 */
export function readParts(json) {
  if (json.length > MAX_CHARS) return null;
  let parts;
  try {
    parts = JSON.parse(json);
  } catch {
    return null;
  }
  const isValid =
    Array.isArray(parts) &&
    parts.length > 0 &&
    parts.every((p) => isVector(p?.position) && isVector(p.size));
  return isValid ? parts.map(cleanPart) : null;
}

/**
 * 붙여 넣을 블록들의 자리를 정한다. 복사한 자리에 놓되, 그 자리에 이미 블록이 있으면 빌 때까지 복제처럼 옆(+x)으로 옮긴다.
 * 그래서 같은 맵에 여러 번 붙여 넣으면 옆으로 줄지어 놓인다.
 * @returns {boolean} 놓을 수 있는지. 옮긴 자리가 맵의 범위를 넘으면 false. 그대로 놓으면 저장할 때 잘려 간격이 무너진다
 */
export function placeParts(parts, existing, dimension) {
  if (dimension === "2d") for (const part of parts) part.position[2] = 0;
  const key = (part) => part.position.map(round).join();
  const taken = new Set([...existing].map(key));
  const distance = copyDistance(parts);
  while (parts.some((part) => taken.has(key(part))))
    for (const part of parts)
      part.position[0] = round(part.position[0] + distance);
  return parts.every((part) => part.position[0] <= MAX_POSITION);
}

/**
 * 고른 블록들을 distance 만큼씩 옮기며 count 번 복제한다. 바로 자리를 잡을 수 있게 잠금은 푼다. id 는 맵에 넣을 때 새로 매긴다.
 * @returns 맵의 범위를 넘는 자리가 있으면 null. 그대로 놓으면 저장할 때 잘려 간격이 무너진다
 */
export function copyInRow(parts, count, distance) {
  const copies = [];
  for (let i = 1; i <= count; i++)
    for (const part of parts) {
      const position = part.position.map((v, axis) =>
        distance[axis] ? round(v + distance[axis] * i) : v,
      );
      if (position.some((v) => Math.abs(v) > MAX_POSITION)) return null;
      copies.push({ ...structuredClone(part), position, locked: false });
    }
  return copies;
}

const placeOf = (part) => `${part.position.join()}/${part.size.join()}`;

/**
 * 줄지어 복제한 블록이 맵의 블록이나 앞서 복제한 것과 자리도 크기도 똑같은지. 그러면 보이지 않는 블록이 생긴다.
 * 고를 때부터 겹쳐 있던 블록끼리는 묻지 않는다.
 * @param copies copyInRow 의 결과
 * @param groupSize 한 번에 복제한 블록 수(고른 블록 수)
 */
export function isRowHidden(copies, groupSize, existing) {
  const taken = new Set(Array.from(existing, placeOf));
  for (let i = 0; i < copies.length; i += groupSize) {
    const places = copies.slice(i, i + groupSize).map(placeOf);
    if (places.some((place) => taken.has(place))) return true;
    for (const place of places) taken.add(place);
  }
  return false;
}

/** 자리가 똑같은 블록이 있는지. 3D 에서 z 만 다르던 블록을 2D 맵에 붙이면 겹친다 */
export const hasOverlap = (parts) =>
  new Set(parts.map((part) => part.position.join())).size < parts.length;
