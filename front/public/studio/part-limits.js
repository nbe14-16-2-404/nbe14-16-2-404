// 블록의 크기와 자리의 범위. 서버(Part.normalize)와 같다. 에디터가 넘게 두면 저장할 때 서버만 잘라 맞춰 화면과 달라진다.
export const MIN_SIZE = 0.1;
export const MAX_SIZE = 2000;
export const MAX_POSITION = 5000;
export const MAX_LAYER = 10; // 2D에서 그리는 순서는 -10~10

export const clamp = (v, min, max) => Math.min(max, Math.max(min, v));
export const clampSize = (v) => clamp(v, MIN_SIZE, MAX_SIZE);
export const clampLayer = (v) => clamp(Math.round(v), -MAX_LAYER, MAX_LAYER);
export const clampPosition = (v) => clamp(v, -MAX_POSITION, MAX_POSITION);
