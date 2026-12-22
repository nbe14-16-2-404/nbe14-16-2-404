// 플레이 화면 (로블록스 Player 앱에 해당).
//
// 흐름
//  1. 웹소켓 연결 → 서버가 init(맵 전체 + 플레이어 목록)을 보낸다.
//  2. 매 프레임: 내 캐릭터는 여기서 바로 움직이고(입력 지연 없음), 위치를 초당 20번 서버에 보낸다.
//  3. 서버 tick(초당 20번): 다른 플레이어 위치 + 스크립트가 바꾼 블록만 받아서 반영한다.
//  4. 서버가 teleport 를 보내면(리스폰 등) 내 캐릭터를 그 자리로 옮긴다.
import * as THREE from 'three';
import { SceneView, createAvatar, moveAndCollide, GRAVITY, WALK_SPEED, JUMP_SPEED } from './engine.js';
import { askNickname } from './nickname.js';

const params = new URLSearchParams(location.search);
const gameId = params.get('game');
const draft = params.get('draft') === '1';

// 탭마다 다른 닉네임으로 멀티플레이를 시험할 수 있게 sessionStorage 를 쓴다
let name = sessionStorage.getItem('bloxName');
if (!name) {
  const suggested = 'Player' + Math.floor(Math.random() * 9000 + 1000);
  name = await askNickname(suggested) || suggested;
  sessionStorage.setItem('bloxName', name);
}

const $ = (id) => document.getElementById(id);
const overlay = $('overlay');

let view = null;
let me = null; // { id, pos, vel, n, grounded, avatar, yaw }
const others = new Map(); // id -> { avatar, target, yaw }
const keys = new Set();
let camYaw = 0;
let camDist = 22;

const proto = location.protocol === 'https:' ? 'wss' : 'ws';
const ws = new WebSocket(`${proto}://${location.host}/ws/play?game=${encodeURIComponent(gameId)}&draft=${draft ? 1 : 0}&name=${encodeURIComponent(name)}`);

ws.onmessage = (ev) => {
  const m = JSON.parse(ev.data);
  switch (m.t) {
    case 'init': return onInit(m);
    case 'tick': return onTick(m);
    case 'join': return addOther(m.player);
    case 'leave': return removeOther(m.id);
    case 'teleport':
      if (!me) return;
      me.pos = m.p.slice();
      me.vel = [0, 0, 0];
      me.n = m.n;
      return;
    case 'msg': return toast(m.text);
    case 'stats': return renderStats(m.rows);
    case 'log': return logLine(m.level, m.text);
    case 'chat': return chatLine(m.name, m.text);
  }
};
ws.onclose = (ev) => {
  overlay.hidden = false;
  overlay.textContent = '연결이 끊겼습니다. ' + (ev.reason || '') + ' (새로고침하면 다시 들어갑니다)';
};

function onInit(m) {
  overlay.hidden = true;
  $('title').textContent = m.title;
  $('badge').textContent = (m.draft ? '테스트 플레이' : '공개 게임') + ' · ' + m.dimension.toUpperCase();
  $('badge').className = 'badge ' + (m.draft ? 'draft' : 'live');
  $('help').innerHTML = m.dimension === '2d'
    ? '<b>← →</b> 또는 <b>A D</b> 이동 · <b>Space</b> 점프'
    : '<b>W A S D</b> 이동 · <b>Space</b> 점프 · <b>마우스 드래그</b> 카메라 회전 · <b>휠</b> 줌';
  $('help').innerHTML += ' · <b>Enter</b> 채팅';
  if (m.draft) $('console').hidden = false;

  view = new SceneView($('viewport'), { dimension: m.dimension });
  for (const p of m.parts) view.upsertPart(p);
  for (const p of m.players) {
    if (p.id === m.you) {
      me = { id: p.id, pos: p.p.slice(), vel: [0, 0, 0], n: m.n, grounded: false, yaw: 0, avatar: createAvatar(p.name, p.color) };
      view.scene.add(me.avatar);
    } else {
      addOther(p);
    }
  }
  requestAnimationFrame(frame);
}

function onTick(m) {
  for (const p of m.players) {
    if (me && p.id === me.id) continue;
    const o = others.get(p.id);
    if (o) { o.target = p.p; o.yaw = p.r; }
  }
  for (const part of m.parts || []) view.upsertPart(part);
  for (const id of m.removed || []) view.removePart(id);
}

function addOther(p) {
  if (!view || others.has(p.id) || (me && p.id === me.id)) return;
  const avatar = createAvatar(p.name, p.color);
  avatar.position.set(...p.p);
  view.scene.add(avatar);
  others.set(p.id, { avatar, target: p.p, yaw: 0 });
}

function removeOther(id) {
  const o = others.get(id);
  if (o) view.scene.remove(o.avatar);
  others.delete(id);
}

// ---------------------------------------------------------------- 입력
addEventListener('keydown', (e) => {
  if (e.target === chatInput) return; // 채팅 입력 중에는 캐릭터를 움직이지 않는다
  if (e.key === 'Enter' || e.key === '/') {
    e.preventDefault();
    openChat();
    return;
  }
  if (['Space', 'ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.code)) e.preventDefault();
  keys.add(e.code);
});
addEventListener('keyup', (e) => keys.delete(e.code));
addEventListener('blur', () => keys.clear());

let dragging = false;
$('viewport').addEventListener('pointerdown', () => { dragging = true; });
addEventListener('pointerup', () => { dragging = false; });
addEventListener('pointermove', (e) => { if (dragging) camYaw -= e.movementX * 0.006; });
$('viewport').addEventListener('wheel', (e) => {
  e.preventDefault();
  if (view.dimension === '2d') {
    view.orthoHeight = Math.min(80, Math.max(16, view.orthoHeight * (e.deltaY > 0 ? 1.1 : 0.9)));
    view.resize();
  } else {
    camDist = Math.min(60, Math.max(8, camDist * (e.deltaY > 0 ? 1.1 : 0.9)));
  }
}, { passive: false });

// ---------------------------------------------------------------- 채팅
// 채팅은 서버로 보내고, 서버가 모두에게 돌려준다. 스크립트도 players.onChat 으로 받는다 (끝말잇기 단어 입력).
const chatInput = $('chat-input');

function openChat() {
  keys.clear();
  chatInput.hidden = false;
  chatInput.focus();
}

chatInput.addEventListener('keydown', (e) => {
  e.stopPropagation();
  if (e.key === 'Enter' && !e.isComposing) {
    const text = chatInput.value.trim();
    if (text && ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify({ t: 'chat', text }));
    chatInput.value = '';
    chatInput.blur();
  } else if (e.key === 'Escape') {
    chatInput.value = '';
    chatInput.blur();
  }
});
chatInput.addEventListener('blur', () => { chatInput.hidden = true; });

function chatLine(name, text) {
  const line = document.createElement('div');
  line.className = 'chat-line';
  const b = document.createElement('b');
  b.textContent = name;
  line.append(b, document.createTextNode(text));
  const log = $('chat-log');
  log.appendChild(line);
  while (log.children.length > 8) log.firstChild.remove();
}

// ---------------------------------------------------------------- 프레임
let last = performance.now();
let sendAcc = 0;

function frame(now) {
  const dt = Math.min(0.05, (now - last) / 1000);
  last = now;
  if (me) stepMe(dt);
  for (const o of others.values()) {
    // 서버에서 받은 위치 쪽으로 부드럽게 따라간다 (보간)
    o.avatar.position.lerp(new THREE.Vector3(...o.target), Math.min(1, dt * 12));
    o.avatar.rotation.y = o.yaw;
  }
  updateCamera();
  view.render();

  sendAcc += dt;
  if (me && sendAcc >= 0.05 && ws.readyState === WebSocket.OPEN) {
    sendAcc = 0;
    ws.send(JSON.stringify({ t: 'pos', n: me.n, p: me.pos.map((v) => Math.round(v * 1000) / 1000), r: me.yaw }));
  }
  requestAnimationFrame(frame);
}

function stepMe(dt) {
  const is2d = view.dimension === '2d';
  const k = (...codes) => codes.some((c) => keys.has(c));
  let ix = 0, iz = 0;
  if (is2d) {
    ix = (k('KeyD', 'ArrowRight') ? 1 : 0) - (k('KeyA', 'ArrowLeft') ? 1 : 0);
  } else {
    // 카메라 기준 앞/오른쪽 방향으로 바꾼다
    const fwd = (k('KeyW', 'ArrowUp') ? 1 : 0) - (k('KeyS', 'ArrowDown') ? 1 : 0);
    const right = (k('KeyD', 'ArrowRight') ? 1 : 0) - (k('KeyA', 'ArrowLeft') ? 1 : 0);
    ix = -Math.sin(camYaw) * fwd + Math.cos(camYaw) * right;
    iz = -Math.cos(camYaw) * fwd - Math.sin(camYaw) * right;
    const len = Math.hypot(ix, iz);
    if (len > 1) { ix /= len; iz /= len; }
  }
  me.vel[0] = ix * WALK_SPEED;
  me.vel[2] = iz * WALK_SPEED;
  if (ix !== 0 || iz !== 0) me.yaw = Math.atan2(-ix, -iz);
  if (k('Space') && me.grounded) me.vel[1] = JUMP_SPEED;
  me.vel[1] = Math.max(-80, me.vel[1] - GRAVITY * dt);

  me.grounded = moveAndCollide(me.pos, me.vel, dt, [...view.parts.values()], is2d);
  me.avatar.position.set(...me.pos);
  me.avatar.rotation.y = me.yaw;
}

function updateCamera() {
  if (!me) return;
  const [x, y, z] = me.pos;
  if (view.dimension === '2d') {
    view.ortho.position.set(x, y + 3, 100);
    view.ortho.lookAt(x, y + 3, 0);
  } else {
    view.persp.position.set(x + Math.sin(camYaw) * camDist, y + camDist * 0.45, z + Math.cos(camYaw) * camDist);
    view.persp.lookAt(x, y + 2, z);
  }
}

// ---------------------------------------------------------------- HUD
function toast(text) {
  const el = document.createElement('div');
  el.className = 'toast';
  el.textContent = text;
  $('toasts').appendChild(el);
  setTimeout(() => el.remove(), 4000);
}

function renderStats(rows) {
  const keysInUse = [...new Set(rows.flatMap((r) => Object.keys(r.stats)))];
  const table = document.createElement('table');
  const head = table.insertRow();
  for (const h of ['플레이어', ...keysInUse]) head.insertCell().textContent = h;
  for (const r of rows) {
    const tr = table.insertRow();
    if (me && r.id === me.id) tr.className = 'me';
    tr.insertCell().textContent = r.name;
    for (const key of keysInUse) tr.insertCell().textContent = r.stats[key] ?? '';
  }
  $('leaderboard').replaceChildren(table);
}

function logLine(level, text) {
  const box = $('console');
  box.hidden = false;
  const line = document.createElement('div');
  line.className = 'log ' + level;
  line.textContent = new Date().toLocaleTimeString() + '  ' + text;
  $('console-lines').appendChild(line);
  $('console-lines').scrollTop = 1e9;
}
$('console-close').onclick = () => { $('console').hidden = true; };
