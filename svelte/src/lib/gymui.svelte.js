// The workout/cardio sheets and their timers. One shared 250 ms ticker drives the warmup,
// timed-set, rest, cardio and session clocks while any of them needs it.
import { ui, store, save, say } from './store.svelte.js';
import { setMark } from './model.js';
import { dayStats, clock } from './stats.js';
import { reduced } from './motion.js';
import { confetti } from './effects.js';
import {
  WARMUP_SECS, restLen, newCardio, saveCardioLog, machineOf, mmss,
  sheetCtx, activeExercise, startSession
} from './gym.js';

export const live = $state({ now: Date.now() });
export const dial = $state({ open: false, kind: '' }); // 'warm' | 'hold' | 'rest' | 'session' | 'cardio'
export const warm = $state({ end: 0, total: WARMUP_SECS, rang: false });
export const hold = $state({ active: false, running: false, end: 0, left: 0, total: 0, name: '', sub: '', kg: '', onDone: null });
export const rest = $state({ end: 0, total: 0, rang: false, label: '', sub: '' });
export const cardio = $state({ s: null }); // the live cardio timer session, if any
export const sheet = $state({ closing: false, openEx: null, backTo: null, pack: false });
export const bus = new EventTarget(); // 'marked' after "Mark gym done", so Today can play its effects

// ---------- ticker ----------
let ticker = null;
const needed = () =>
  Boolean(ui.gym) || rest.end > 0 || warm.end > 0 || (hold.active && hold.running) || Boolean(cardio.s?.running) || dial.open;
function tick() {
  live.now = Date.now();
  checkWarm();
  checkHold();
  checkRest();
  checkCardio();
  if (!needed()) { clearInterval(ticker); ticker = null; }
}
export function wake() { live.now = Date.now(); if (!ticker) ticker = setInterval(tick, 250); }

// ---------- sound ----------
let audio = null;
function beepsAt(secs) {
  const out = [];
  try {
    audio = audio || new (window.AudioContext || window.webkitAudioContext)();
    if (audio.state === 'suspended') audio.resume();
    [0, 0.28, 0.56].forEach((off, i) => {
      const o = audio.createOscillator(), g = audio.createGain();
      const at = audio.currentTime + Math.max(0, secs) + off;
      o.frequency.value = i === 2 ? 1175 : 880;
      g.gain.setValueAtTime(0.0001, at);
      g.gain.exponentialRampToValueAtTime(0.35, at + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, at + 0.22);
      o.connect(g).connect(audio.destination);
      o.start(at); o.stop(at + 0.25);
      out.push(o);
    });
  } catch (e) { /* no sound: vibration and the screen still signal the end */ }
  return out;
}
const stopAll = (list) => { for (const o of list) { try { o.stop(); } catch (e) { /* already stopped */ } } list.length = 0; };

// ---------- dial visibility ----------
export const restRunning = () => rest.end > 0 && live.now < rest.end;
export const warmRunning = () => warm.end > 0 && live.now < warm.end;
export const holdLeft = () => (!hold.active ? 0 : hold.running ? Math.max(0, (hold.end - live.now) / 1000) : hold.left);
export const anyTimerRunning = () => restRunning() || warmRunning() || hold.active || Boolean(cardio.s?.running);

export function activeDialKind() {
  if (hold.active) return 'hold';
  if (warmRunning() || warm.rang) return 'warm';
  if (restRunning() || rest.rang) return 'rest';
  if (cardio.s && (cardio.s.running || cardioElapsed() > 0)) return 'cardio';
  return '';
}
export function openDial(kind = activeDialKind()) {
  if (!kind) return;
  dial.kind = kind;
  dial.open = true;
  wake();
}
export function hideDial() {
  dial.open = false;
}
export function openSessionDial() {
  dial.kind = 'session';
  dial.open = true;
  wake();
}

// ---------- warmup timer (5 min on explicit Start session, never logged) ----------
const warmBeeps = [];
let warmRangTimer = null;
export function startWarmup(secs = WARMUP_SECS) {
  clearTimeout(warmRangTimer);
  warm.rang = false;
  warm.end = Date.now() + secs * 1000;
  warm.total = secs;
  stopAll(warmBeeps);
  warmBeeps.push(...beepsAt(secs));
  dial.kind = 'warm';
  dial.open = true;
  wake();
}
export function moreWarmup(add = 60) {
  if (warm.end > Date.now()) {
    const left = (warm.end - Date.now()) / 1000 + add;
    warm.end = Date.now() + left * 1000;
    warm.total = Math.max(warm.total, left);
    stopAll(warmBeeps);
    warmBeeps.push(...beepsAt(left));
  } else startWarmup(WARMUP_SECS + add);
}
export function stopWarmup() {
  warm.end = 0;
  warm.rang = false;
  clearTimeout(warmRangTimer);
  stopAll(warmBeeps);
  if (dial.kind === 'warm') dial.open = false;
}
export function beginSession(dIso, sesKey) {
  startSession(store.data, dIso, sesKey);
  save();
  startWarmup(WARMUP_SECS);
}
function checkWarm() {
  if (warm.end > 0 && Date.now() >= warm.end) {
    warm.end = 0;
    warmBeeps.length = 0;
    navigator.vibrate?.([220, 120, 220]);
    warm.rang = true;
    clearTimeout(warmRangTimer);
    warmRangTimer = setTimeout(() => {
      warm.rang = false;
      if (dial.kind === 'warm') dial.open = false;
    }, 2400);
  }
}

// ---------- timed exercise set (Plank, Farmer's carry, etc.) ----------
const holdBeeps = [];
export function startHold({ secs, name, sub = '', kg = '', onDone = null }) {
  const dur = Math.max(5, Math.round(Number(secs) || 30));
  stopRest();
  stopWarmup();
  hold.active = true;
  hold.running = true;
  hold.total = dur;
  hold.left = dur;
  hold.end = Date.now() + dur * 1000;
  hold.name = name || 'Timed set';
  hold.sub = sub;
  hold.kg = kg;
  hold.onDone = onDone;
  stopAll(holdBeeps);
  holdBeeps.push(...beepsAt(dur));
  dial.kind = 'hold';
  dial.open = true;
  wake();
}
export function toggleHold() {
  if (!hold.active) return;
  live.now = Date.now();
  if (hold.running) {
    hold.left = Math.max(0, (hold.end - Date.now()) / 1000);
    hold.running = false;
    stopAll(holdBeeps);
  } else {
    hold.running = true;
    hold.end = Date.now() + hold.left * 1000;
    stopAll(holdBeeps);
    if (hold.left > 0) holdBeeps.push(...beepsAt(hold.left));
    wake();
  }
}
export function cancelHold() {
  hold.active = false;
  hold.running = false;
  hold.end = 0;
  hold.left = 0;
  hold.onDone = null;
  stopAll(holdBeeps);
  if (dial.kind === 'hold') dial.open = false;
}
export function finishHold(secsOverride = null) {
  if (!hold.active) return;
  const elapsed = hold.total - holdLeft();
  const doneSecs = Math.max(1, Math.round(secsOverride ?? (elapsed > 0 ? elapsed : hold.total)));
  const cb = hold.onDone;
  cancelHold();
  cb?.(doneSecs);
}
function checkHold() {
  if (hold.active && hold.running && Date.now() >= hold.end) {
    holdBeeps.length = 0;
    navigator.vibrate?.([260, 100, 260]);
    finishHold(hold.total);
  }
}

// ---------- rest timer (runs off a fixed end time, so it survives redraws and short sleeps) ----------
const restBeeps = [];
let rangTimer = null;
function defaultRestMeta() {
  if (!ui.gym || ui.gym === 'cardio') return { name: 'Rest', sub: '' };
  const ctx = sheetCtx(store.data, ui.date, ui.gym, clock().today);
  return ctx ? activeExercise(store.data, ui.date, ctx, null, sheet.openEx) : { name: 'Rest', sub: '' };
}
export function startRest(secs = restLen(store.data), meta = null) {
  clearTimeout(rangTimer);
  if (warmRunning()) stopWarmup();
  rest.rang = false;
  rest.end = Date.now() + secs * 1000;
  rest.total = secs;
  if (meta) {
    rest.label = meta.name || 'Rest';
    rest.sub = meta.sub || '';
  } else if (!rest.label) {
    const m = defaultRestMeta();
    rest.label = m.name;
    rest.sub = m.sub;
  }
  stopAll(restBeeps);
  restBeeps.push(...beepsAt(secs));
  dial.kind = 'rest';
  dial.open = true;
  wake();
}
export function stopRest() {
  rest.end = 0;
  rest.rang = false;
  clearTimeout(rangTimer);
  stopAll(restBeeps);
  if (dial.kind === 'rest') dial.open = false;
}
export function moreRest() {
  if (rest.end > Date.now()) {
    const left = (rest.end - Date.now()) / 1000 + 15;
    rest.end = Date.now() + left * 1000;
    rest.total = Math.max(rest.total, left);
    stopAll(restBeeps);
    restBeeps.push(...beepsAt(left));
    dial.kind = 'rest';
    dial.open = true;
  } else startRest(restLen(store.data) + 15);
}
export function setRestLen(s) {
  store.data.settings.rest = s;
  save();
  if (rest.end > Date.now()) startRest(s);
}
function checkRest() {
  if (rest.end > 0 && Date.now() >= rest.end) {
    rest.end = 0;
    restBeeps.length = 0;
    navigator.vibrate?.([220, 120, 220]);
    rest.rang = true;
    clearTimeout(rangTimer);
    rangTimer = setTimeout(() => {
      rest.rang = false;
      if (dial.kind === 'rest' && !restRunning()) dial.open = false;
    }, 2600);
  }
}

// ---------- cardio timer ----------
const cBeeps = [];
export const cardioElapsed = () => { const s = cardio.s; return s ? s.acc + (s.running ? (live.now - s.startedAt) / 1000 : 0) : 0; };

// The session the cardio sheet shows for the current day (a running one from another day stays).
export function cardioSession() {
  const s = cardio.s;
  if (s && (s.date === ui.date || cardioElapsed() > 0)) return s;
  cardio.s = newCardio(store.data, ui.date);
  return cardio.s;
}
export function toggleCardio() {
  const s = cardio.s;
  if (!s) return;
  live.now = Date.now();
  if (s.running) { s.acc = cardioElapsed(); s.running = false; stopAll(cBeeps); }
  else {
    s.running = true; s.startedAt = Date.now();
    stopAll(cBeeps);
    if (s.goal - s.acc > 0) cBeeps.push(...beepsAt(s.goal - s.acc));
    dial.kind = 'cardio';
    dial.open = true;
    wake();
  }
}
export function resetCardio() {
  stopAll(cBeeps);
  cardio.s = null;
  if (dial.kind === 'cardio') dial.open = false;
}
export function saveCardio(secs) {
  const s = cardio.s;
  if (!s) return;
  const at = clock();
  const prev = dayStats(store.data, s.date, at).pct || 0;
  const log = saveCardioLog(store.data, s, secs);
  stopAll(cBeeps);
  cardio.s = null;
  if (dial.kind === 'cardio') dial.open = false;
  save();
  const full = log.status === 'done';
  say(full ? `Cardio done: ${log.name} ${mmss(log.secs)}` : `Saved ${mmss(log.secs)} of ${mmss(log.goal)}`);
  if (ui.gym === 'cardio') closeGym();
  if (full && dayStats(store.data, s.date, at).pct === 100 && prev < 100) confetti();
}
function checkCardio() {
  const s = cardio.s;
  if (!s || s.rang) return;
  const el = cardioElapsed();
  if (el >= s.goal) {
    s.rang = true;
    navigator.vibrate?.([300, 120, 300, 120, 300]);
    if (machineOf(store.data, s.machine)?.mode === 'down') saveCardio(s.goal); // a countdown ends itself
  }
}

// ---------- the sheet ----------
export function openGym(id) {
  if (id === 'cardio') cardioSession();
  ui.gym = id;
  sheet.openEx = null;
  sheet.pack = false;
  rest.label = '';
  rest.sub = '';
  document.body.classList.add('locked');
  try { history.pushState({ gym: true }, ''); } catch (e) { /* some browsers refuse on file:// */ }
  wake();
}
// From inside a workout: open cardio, and come back to the workout when it closes.
export function openCardioFrom(id) {
  sheet.backTo = id;
  cardioSession();
  ui.gym = 'cardio';
}
export function closeGym(fromBack = false) {
  if (ui.gym === 'cardio' && sheet.backTo) {
    if (cardio.s && cardioElapsed() === 0) cardio.s = null;
    if (dial.kind === 'cardio' && !cardio.s?.running) dial.open = false;
    ui.gym = sheet.backTo; sheet.backTo = null; return;
  }
  if (!ui.gym || sheet.closing) return;
  sheet.closing = true;
  if (ui.gym === 'cardio' && cardio.s && cardioElapsed() === 0) cardio.s = null; // nothing started: forget the choices
  if (!fromBack && history.state?.gym) { try { history.back(); } catch (e) { /* ignore */ } }
  stopRest();
  stopWarmup();
  cancelHold();
  if (!cardio.s?.running) dial.open = false;
  document.body.classList.remove('locked');
  setTimeout(() => { ui.gym = null; sheet.closing = false; sheet.pack = false; }, reduced() ? 0 : 280);
}

// "Mark gym done": mark the block, close, then let Today play the mark effects.
export function finishGym(id, dIso) {
  const at = clock();
  const prev = dayStats(store.data, dIso, at).pct || 0;
  if (store.data.logs[dIso]?.marks?.[id] !== 'done') { setMark(store.data, dIso, id, 'done'); save(); }
  closeGym();
  setTimeout(() => bus.dispatchEvent(new CustomEvent('marked', { detail: { id, status: 'done', prev } })), reduced() ? 0 : 320);
}
