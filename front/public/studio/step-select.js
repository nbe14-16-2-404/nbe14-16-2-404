// 블록을 옮기고 키우는 간격을 고르는 칸. 게임 데이터가 아니라 이 브라우저에만 기억한다.
import { readStep } from "./nudge.js";

const $ = (id) => document.getElementById(id);

const STEP_KEY = "studioStep";
let step = readStep(null);
try {
  step = readStep(localStorage.getItem(STEP_KEY));
} catch {
  /* 저장소를 못 쓰면 기본값을 쓴다 */
}

/** 지금 고른 간격 */
export const getStep = () => step;

export function mountStepSelect() {
  const stepSelect = $("step");
  stepSelect.value = step;
  let isStepClicked = false;
  stepSelect.onpointerdown = () => (isStepClicked = true);
  stepSelect.onblur = () => (isStepClicked = false);
  stepSelect.onchange = () => {
    step = readStep(stepSelect.value);
    // 마우스로 골랐으면 바로 화살표 키로 블록을 옮길 수 있게 포커스를 뺀다.
    // 키보드로 고를 때는 화살표를 누를 때마다 change 가 올 수 있어, 빼면 더 고를 수 없다
    if (isStepClicked) stepSelect.blur();
    try {
      localStorage.setItem(STEP_KEY, step);
    } catch {
      /* 저장 공간이 없으면 이 화면에서만 쓴다 */
    }
  };
}
