// 웹 에디터 (로블록스 Studio 에 해당).
//
//  - 가운데: 3D/2D 뷰. 블록 클릭으로 선택, 기즈모(화살표)로 이동·크기 조절
//  - 왼쪽: 탐색기(블록 목록 + 서버 스크립트), 오른쪽: 속성 패널, 아래: 스크립트 편집기
//  - 저장 = draft 저장, 테스트 플레이 = draft 로 새 방 열기, 발행 = draft 를 공개 버전으로 복사
//
// 에디터는 렌더링을 engine.js 의 SceneView 와 함께 쓴다. 그래서 에디터에서 보이는 모습 = 플레이 화면 모습.
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { TransformControls } from 'three/addons/controls/TransformControls.js';
import { SceneView } from './engine.js';
import { mountCodeEditor, focusCode } from './code-editor.js';

const $ = (id) => document.getElementById(id);
const gameId = new URLSearchParams(location.search).get('game');

let view, orbit, gizmo, grid;
let dimension = '3d';
let selected = null;
let gizmoMode = 'translate';
let dirty = false;

const round = (v) => Math.round(v * 100) / 100;
const newId = () => 'p' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);

// ---------------------------------------------------------------- 불러오기
const res = await fetch(`/api/games/${gameId}`);
if (!res.ok) {
  document.body.textContent = '게임을 찾을 수 없습니다.';
  throw new Error('not found');
}
const game = await res.json();
dimension = game.draft.dimension;
$('title').value = game.title;
$('description').value = game.description || '';
$('script').value = game.draft.script || '';
mountCodeEditor($('script')); // 기다리지 않는다. 늦게 떠도 맵은 먼저 편집할 수 있게
$('dimension').value = dimension;
document.title = game.title + ' - 에디터';

view = new SceneView($('viewport'), { dimension, background: '#cfd8e3' });
for (const p of game.draft.parts) upsert(p);
setupControls();
renderTree();
setStatus(game.published ? `공개 v${game.version}` : '아직 발행 안 됨');

(function loop() {
  orbit.update();
  view.render();
  requestAnimationFrame(loop);
})();

// ---------------------------------------------------------------- 장면 / 카메라 / 기즈모
/** 에디터에서는 완전히 투명한 블록도 흐릿하게 보여서 선택할 수 있게 한다 */
function upsert(part) {
  const mesh = view.upsertPart(part);
  if ((part.transparency || 0) >= 1) {
    mesh.visible = true;
    mesh.userData.base.transparent = true;
    mesh.userData.base.opacity = 0.15;
  }
  return mesh;
}

function setupControls() {
  const dom = view.renderer.domElement;
  const is2d = dimension === '2d';
  if (orbit) orbit.dispose();
  if (gizmo) {
    gizmo.detach();
    view.scene.remove(gizmo.getHelper());
    gizmo.dispose();
  }
  if (grid) view.scene.remove(grid);

  orbit = new OrbitControls(view.camera, dom);
  if (is2d) {
    // 2D: 회전 없이 옆에서만. 드래그 = 화면 이동, 휠 = 줌
    orbit.enableRotate = false;
    orbit.screenSpacePanning = true;
    orbit.mouseButtons = { LEFT: THREE.MOUSE.PAN, MIDDLE: THREE.MOUSE.DOLLY, RIGHT: THREE.MOUSE.PAN };
    view.ortho.position.set(0, 5, 100);
    orbit.target.set(0, 5, 0);
  } else {
    // 3D: 왼쪽 드래그 = 회전, 오른쪽 드래그 = 이동, 휠 = 줌
    view.persp.position.set(30, 30, 40);
    orbit.target.set(0, 0, -10);
  }

  gizmo = new TransformControls(view.camera, dom);
  gizmo.setTranslationSnap(0.5);
  gizmo.setScaleSnap(0.5);
  gizmo.setMode(gizmoMode);
  gizmo.showZ = !is2d;
  gizmo.addEventListener('dragging-changed', (e) => { orbit.enabled = !e.value; });
  gizmo.addEventListener('objectChange', onGizmoChange);
  view.scene.add(gizmo.getHelper());

  grid = new THREE.GridHelper(200, 100, '#7f8c8d', '#b2bec3');
  if (is2d) grid.rotation.x = Math.PI / 2;
  view.scene.add(grid);

  if (selected && view.meshes.has(selected)) gizmo.attach(view.meshes.get(selected));
}

/** 기즈모로 끌 때: 메시의 위치·크기(scale)를 블록 데이터에 반영 */
function onGizmoChange() {
  const part = view.parts.get(selected);
  const mesh = view.meshes.get(selected);
  if (!part || !mesh) return;
  part.position = mesh.position.toArray().map(round);
  part.size = mesh.scale.toArray().map((v) => Math.max(0.5, round(Math.abs(v))));
  if (dimension === '2d') part.position[2] = 0;
  upsert(part);
  fillProps(part);
  markDirty();
}

// 클릭으로 선택 (드래그로 카메라를 돌린 경우는 제외)
let downAt = null;
view.renderer.domElement.addEventListener('pointerdown', (e) => { downAt = [e.clientX, e.clientY]; });
view.renderer.domElement.addEventListener('pointerup', (e) => {
  if (!downAt || Math.hypot(e.clientX - downAt[0], e.clientY - downAt[1]) > 4) return;
  if (gizmo.dragging || gizmo.axis) return; // 기즈모 손잡이를 누른 것
  const rect = view.renderer.domElement.getBoundingClientRect();
  const ndc = new THREE.Vector2(((e.clientX - rect.left) / rect.width) * 2 - 1, -((e.clientY - rect.top) / rect.height) * 2 + 1);
  const ray = new THREE.Raycaster();
  ray.setFromCamera(ndc, view.camera);
  const hit = ray.intersectObjects([...view.meshes.values()], false)[0];
  select(hit ? hit.object.userData.partId : null);
});

// ---------------------------------------------------------------- 선택 / 탐색기 / 속성
function select(id) {
  selected = id;
  if (id && view.meshes.has(id)) gizmo.attach(view.meshes.get(id));
  else gizmo.detach();
  const part = id && view.parts.get(id);
  $('props').hidden = !part;
  $('props-empty').hidden = !!part;
  if (part) fillProps(part);
  renderTree();
}

function renderTree() {
  const ul = $('tree');
  ul.replaceChildren();
  for (const part of view.parts.values()) {
    const li = document.createElement('li');
    li.className = 'tree-item' + (part.id === selected ? ' selected' : '');
    li.textContent = (part.kind === 'Spawn' ? '🚩 ' : '🟫 ') + part.name;
    li.onclick = () => select(part.id);
    ul.appendChild(li);
  }
}

const form = $('props');
function fillProps(p) {
  form.name.value = p.name;
  form.kind.value = p.kind || 'Part';
  ['px', 'py', 'pz'].forEach((k, i) => { form[k].value = p.position[i]; });
  ['sx', 'sy', 'sz'].forEach((k, i) => { form[k].value = p.size[i]; });
  form.color.value = p.color;
  form.transparency.value = p.transparency || 0;
  form.canCollide.checked = p.canCollide !== false;
  form.text.value = p.text || '';
  form.pz.disabled = dimension === '2d';
}

form.addEventListener('input', () => {
  const p = view.parts.get(selected);
  if (!p) return;
  const num = (v, fallback) => (Number.isFinite(parseFloat(v)) ? parseFloat(v) : fallback);
  p.name = form.name.value || 'Part';
  p.kind = form.kind.value;
  p.position = ['px', 'py', 'pz'].map((k, i) => num(form[k].value, p.position[i]));
  p.size = ['sx', 'sy', 'sz'].map((k, i) => Math.max(0.1, num(form[k].value, p.size[i])));
  p.color = form.color.value;
  p.transparency = Math.min(1, Math.max(0, num(form.transparency.value, 0)));
  p.canCollide = form.canCollide.checked;
  p.text = form.text.value;
  if (dimension === '2d') p.position[2] = 0;
  upsert(p);
  renderTree();
  markDirty();
});
form.addEventListener('submit', (e) => e.preventDefault());

// ---------------------------------------------------------------- 툴바
function addPart(kind) {
  const t = orbit.target;
  const is2d = dimension === '2d';
  const part = {
    id: newId(),
    name: kind === 'Spawn' ? 'SpawnLocation' : 'Part',
    kind,
    position: is2d ? [Math.round(t.x), Math.round(t.y), 0] : [Math.round(t.x), 0.5, Math.round(t.z)],
    size: kind === 'Spawn' ? [6, 0.5, is2d ? 4 : 6] : [4, 1, is2d ? 6 : 4],
    color: kind === 'Spawn' ? '#dfe6e9' : '#a3a3a3',
    transparency: 0,
    canCollide: true,
  };
  upsert(part);
  select(part.id);
  markDirty();
}

function duplicate() {
  const src = view.parts.get(selected);
  if (!src) return;
  const copy = structuredClone(src);
  copy.id = newId();
  copy.position[0] += src.size[0] + 1;
  upsert(copy);
  select(copy.id);
  markDirty();
}

function remove() {
  if (!selected) return;
  view.removePart(selected);
  select(null);
  markDirty();
}

function setMode(mode) {
  gizmoMode = mode;
  gizmo.setMode(mode);
  $('mode-move').classList.toggle('on', mode === 'translate');
  $('mode-scale').classList.toggle('on', mode === 'scale');
}

$('add-part').onclick = () => addPart('Part');
$('add-spawn').onclick = () => addPart('Spawn');
$('dup').onclick = duplicate;
$('del').onclick = remove;
$('mode-move').onclick = () => setMode('translate');
$('mode-scale').onclick = () => setMode('scale');
$('tree-script').onclick = focusCode;

$('dimension').onchange = (e) => {
  const next = e.target.value;
  if (next === '2d' && !confirm('2D 모드로 바꾸면 모든 블록이 z=0 평면으로 옮겨집니다. 계속할까요?')) {
    e.target.value = dimension;
    return;
  }
  dimension = next;
  if (dimension === '2d') for (const p of view.parts.values()) { p.position[2] = 0; upsert(p); }
  view.setDimension(dimension);
  setupControls();
  if (selected) fillProps(view.parts.get(selected));
  markDirty();
};

for (const id of ['title', 'description', 'script', 'hosts']) $(id).addEventListener('input', markDirty);

// ---------------------------------------------------------------- 게임 설정: 허용 도메인 + 비밀키
$('hosts').value = (game.allowedHosts || []).join('\n');

function renderSecrets(names) {
  const ul = $('secret-list');
  ul.replaceChildren();
  if (!names.length) ul.innerHTML = '<li class="muted small">등록된 비밀키 없음</li>';
  for (const name of names) {
    const li = document.createElement('li');
    li.innerHTML = `<code></code> <span class="muted small">설정됨</span> <button class="btn small" type="button">삭제</button>`;
    li.querySelector('code').textContent = name;
    li.querySelector('button').onclick = async () => {
      const r = await fetch(`/api/games/${gameId}/secrets/${name}`, { method: 'DELETE' });
      if (r.ok) renderSecrets(await r.json());
    };
    ul.appendChild(li);
  }
}
renderSecrets(await (await fetch(`/api/games/${gameId}/secrets`)).json());

$('secret-form').onsubmit = async (e) => {
  e.preventDefault();
  const f = e.target;
  const r = await fetch(`/api/games/${gameId}/secrets/${encodeURIComponent(f.secretName.value.trim())}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ value: f.secretValue.value }),
  });
  if (!r.ok) {
    alert('저장 실패: ' + ((await r.json().catch(() => ({}))).message || r.status));
    return;
  }
  f.secretValue.value = '';
  renderSecrets(await r.json());
  setStatus('비밀키 저장됨 (새로 열리는 방부터 적용)', 'ok');
};

// 기본 입력칸(Monaco 를 못 불러왔을 때): Tab 은 들여쓰기
$('script').addEventListener('keydown', (e) => {
  if (e.key !== 'Tab') return;
  e.preventDefault();
  const ta = e.target;
  const s = ta.selectionStart;
  ta.setRangeText('  ', s, ta.selectionEnd, 'end');
  markDirty();
});

addEventListener('keydown', (e) => {
  const typing = ['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement.tagName);
  if ((e.ctrlKey || e.metaKey) && e.key === 's') { e.preventDefault(); save(); return; }
  if (typing) return;
  if ((e.ctrlKey || e.metaKey) && e.key === 'd') { e.preventDefault(); duplicate(); }
  else if (e.key === 'Delete' || e.key === 'Backspace') remove();
  else if (e.key === '1') setMode('translate');
  else if (e.key === '2') setMode('scale');
});

addEventListener('beforeunload', (e) => { if (dirty) e.preventDefault(); });

// ---------------------------------------------------------------- 저장 / 테스트 / 발행
function markDirty() {
  dirty = true;
  setStatus('저장 안 됨');
}

function setStatus(text, cls = '') {
  $('status').textContent = text;
  $('status').className = 'status ' + cls;
}

async function save() {
  const body = {
    title: $('title').value,
    description: $('description').value,
    place: { dimension, parts: [...view.parts.values()], script: $('script').value },
    allowedHosts: $('hosts').value.split('\n').map((h) => h.trim()).filter(Boolean),
  };
  const r = await fetch(`/api/games/${gameId}/draft`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
  if (!r.ok) {
    setStatus('저장 실패', 'error');
    return null;
  }
  const result = await r.json();
  dirty = false;
  $('script-error').textContent = $('script-error').title = result.scriptError ? '문법 오류: ' + result.scriptError : '';
  setStatus(result.scriptError ? '저장됨 (스크립트 오류 있음)' : '저장됨', result.scriptError ? 'error' : 'ok');
  return result;
}

$('save').onclick = save;

$('test').onclick = async () => {
  // 팝업 차단을 피하려고 클릭 순간에 창을 먼저 연다
  const win = window.open('about:blank', '_blank');
  const result = await save();
  if (result && win) win.location = `/play.html?game=${gameId}&draft=1`;
  else if (win) win.close();
};

$('publish').onclick = async () => {
  const result = await save();
  if (!result) return;
  if (result.scriptError) {
    alert('스크립트 문법 오류가 있어 발행할 수 없습니다.\n' + result.scriptError);
    return;
  }
  const r = await fetch(`/api/games/${gameId}/publish`, { method: 'POST' });
  if (!r.ok) {
    setStatus('발행 실패', 'error');
    return;
  }
  const { version } = await r.json();
  setStatus(`v${version} 발행됨 — 목록에서 누구나 플레이할 수 있어요`, 'ok');
};
