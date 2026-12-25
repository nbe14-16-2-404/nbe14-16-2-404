// 고른 블록들의 속성 칸. 값을 보여 주고, 고친 칸의 값을 블록에 넣는다. 맵을 다시 그리고 기록하는 일은 editor.js 가 한다.
import { hasBlock, hasLocked, setField, sharedValue } from "./multi-edit.js";

const $ = (id) => document.getElementById(id);

const form = $("props");
const alignButtons = $("props-align").querySelectorAll("button");
const MIXED = "여러 값";
// 색 칸은 비워 둘 수 없다. 고를 일이 없는 색으로 두어야, 고른 블록 중 하나의 색으로 모두 맞출 때도 바뀐 것으로 알아챈다
const MIXED_COLOR = "#fefeff";
const TEXT_PLACEHOLDER = form.text.placeholder;
let shownParts = []; // 속성 칸에 마지막으로 보여 준 때의 블록들

/**
 * @param selectedParts 고른 블록들을 주는 함수
 * @param onInput 칸의 값을 블록에 넣을 때마다 그 블록들과 칸 이름을 받는 함수
 * @param onCommit 고치기를 마쳤을 때 부르는 함수. 숫자 칸이면 칸 이름, 아니면 null 을 받는다
 * @param arrange 정렬 버튼을 눌렀을 때 축과 버튼의 값을 받는 함수
 */
export function mountProps({ selectedParts, onInput, onCommit, arrange }) {
  form.addEventListener("input", (e) => {
    const { name, type, value, checked } = e.target;
    const parts = selectedParts();
    setField(parts, name, type === "checkbox" ? checked : value, shownParts);
    onInput(parts, name);
  });
  // 글자를 칠 때마다가 아니라 칸을 벗어나거나 값을 정했을 때 한 번만 기록한다
  form.addEventListener("change", (e) => {
    onCommit(e.target.type === "number" ? e.target.name : null);
  });
  form.addEventListener("submit", (e) => e.preventDefault());
  // "여러 값"인 숫자 칸에서 화살표를 누르면 브라우저가 빈칸을 0으로 보고 모두 가장 작은 값으로 바꾼다
  form.addEventListener("keydown", (e) => {
    const isArrow = e.key === "ArrowUp" || e.key === "ArrowDown";
    if (isArrow && e.target.matches("input[type=number]:placeholder-shown"))
      e.preventDefault();
  });
  for (const button of alignButtons)
    button.onclick = () => arrange(Number(button.dataset.axis), button.value);
}

export function showProps(parts, dimension) {
  $("props").hidden = !parts.length;
  $("props-empty").hidden = !!parts.length;
  shownParts = structuredClone(parts);
  if (!parts.length) return;

  const isMany = parts.length > 1;
  $("props-many").hidden = !isMany;
  $("props-count").textContent = parts.length;
  form.px.closest("fieldset").hidden = isMany;
  if (isMany) fillSize(parts);
  else fillPlacement(parts[0], dimension);
  const isLocked = hasLocked(parts);
  form.px.closest("fieldset").disabled = isLocked;
  form.sx.closest("fieldset").disabled = isLocked;
  $("props-locked").hidden = !isLocked;
  $("props-align").hidden = !isMany;
  $("props-align").disabled = isLocked;
  for (const button of alignButtons)
    button.disabled =
      (button.dataset.axis === "2" && dimension === "2d") ||
      (button.value === "spread" && parts.length < 3);

  const name = sharedValue(parts, (p) => p.name);
  form.name.value = name ?? "";
  form.name.placeholder = name === null ? MIXED : "";
  form.kind.value = sharedValue(parts, (p) => p.kind || "Part") ?? ""; // 없는 값을 넣으면 빈칸이 된다
  form.shape.value = sharedValue(parts, (p) => p.shape || "Block") ?? "";
  const color = sharedValue(parts, (p) => p.color);
  form.color.value = color ?? MIXED_COLOR;
  $("props-color-mixed").hidden = color !== null;
  const transparency = sharedValue(parts, (p) => p.transparency || 0);
  form.transparency.value = transparency ?? "";
  form.transparency.placeholder = transparency === null ? MIXED : "";
  form.layer.closest("label").hidden = dimension !== "2d"; // 3D에서는 쓰지 않는다
  const layer = sharedValue(parts, (p) => p.layer || 0);
  form.layer.value = layer ?? "";
  form.layer.placeholder = layer === null ? MIXED : "";
  const canCollide = sharedValue(parts, (p) => p.canCollide !== false);
  form.canCollide.checked = canCollide === true;
  form.canCollide.indeterminate = canCollide === null;
  const locked = sharedValue(parts, (p) => !!p.locked);
  form.locked.checked = locked === true;
  form.locked.indeterminate = locked === null;
  const text = sharedValue(parts, (p) => p.text || "");
  form.text.value = text ?? "";
  form.text.disabled = !hasBlock(parts); // 글자는 상자에만 보인다
  form.text.placeholder = form.text.disabled
    ? "상자 모양에만 보입니다"
    : text === null
      ? MIXED
      : TEXT_PLACEHOLDER;
}

export function fillPlacement(p, dimension) {
  ["px", "py", "pz"].forEach((k, i) => {
    form[k].value = p.position[i];
  });
  fillSize([p]);
  form.pz.disabled = dimension === "2d";
}

function fillSize(parts) {
  ["sx", "sy", "sz"].forEach((k, i) => {
    const size = sharedValue(parts, (p) => p.size[i]);
    form[k].value = size ?? "";
    form[k].placeholder = size === null ? MIXED : "";
  });
}
