// @vitest-environment jsdom
import { describe, it, expect, vi, beforeAll } from 'vitest';
import { mount, flushSync, unmount } from 'svelte';

beforeAll(() => {
  window.matchMedia = (q) => ({ matches: false, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} });
  HTMLCanvasElement.prototype.getContext = () => null;
  window.confirm = () => true;
  globalThis.CSS = globalThis.CSS || {};
  CSS.escape = CSS.escape || ((v) => String(v).replace(/"/g, '\\"'));
});

const settle = async (ms) => { await vi.advanceTimersByTimeAsync(ms); flushSync(); };
const q = (s) => document.querySelector(s);
const qa = (s) => [...document.querySelectorAll(s)];
const type = (el, v, ev = 'input') => { el.value = v; el.dispatchEvent(new Event(ev, { bubbles: true })); flushSync(); };
const btn = (text, root = document) => [...root.querySelectorAll('button')].find((b) => b.textContent.trim().startsWith(text));

describe('gym and cardio', () => {
  it('logs a workout with rest, extra set, extra exercise, cardio, then packs and marks done', async () => {
    vi.useFakeTimers({ now: new Date(2026, 10, 16, 18, 30) }); // Monday 16 Nov, 18:30
    localStorage.clear();
    document.body.innerHTML = '<div id="app"></div>';
    const { boot, ui, store } = await import('./lib/store.svelte.js');
    const App = (await import('./App.svelte')).default;
    boot();
    const app = mount(App, { target: document.getElementById('app') });
    flushSync();
    await settle(4300); // intro

    // Monday has "Gym: Push" in the sample week
    const opener = q('.block-main');
    expect(opener.textContent).toContain('5 exercises');
    opener.click(); flushSync();
    expect(q('#sheet').classList.contains('open')).toBe(true);
    expect(q('.sheet-title').textContent).toBe('Push');
    expect(q('.sheet-prog').textContent).toContain('0 of 16 sets logged');
    expect(q('.pace.idle')).not.toBeNull();

    // Bench press: heavy 4-6 (default) or form 8-10
    q('.ex-head').click(); flushSync();
    const bench = () => q('.ex[data-ex="bench press"]');
    expect(bench().classList.contains('open')).toBe(true);
    expect([...bench().querySelectorAll('.mode')].map((m) => m.querySelector('b').textContent)).toEqual(['Heavy · 4-6', 'Form · 8-10']);
    expect(bench().querySelector('.mode.heavy').classList.contains('sel')).toBe(true);
    expect(bench().querySelector('.ex-plan').textContent).toBe('4 × 4-6');
    expect(bench().querySelector('.last').textContent).toBe('First heavy session of this one.');
    const setIn = (j, which) => bench().querySelectorAll('.set')[j].querySelectorAll('input')[which === 'kg' ? 0 : 1];

    type(setIn(0, 'kg'), '40');
    type(setIn(0, 'reps'), '8');
    type(setIn(0, 'reps'), '8', 'change');
    const day = '2026-11-16';
    const logged = () => store.data.logs[day].gym['bench press'];
    expect(logged()[0]).toMatchObject({ kg: '40', reps: '8' });
    expect(store.data.logs[day].mode['bench press']).toBe('heavy'); // the range used is recorded with the set
    expect(logged()[0].at).toBeTruthy();
    expect(store.data.logs[day].sessions.s2.start).toBeTruthy(); // the block id of Gym: Push
    expect(bench().querySelectorAll('.set')[0].classList.contains('hit')).toBe(true);

    // the rest timer started by itself
    expect(q('.rest').classList.contains('on')).toBe(true);
    await settle(1000);
    expect(q('#rest-time').textContent).toBe('1:59'); // heavy sets rest 2 minutes

    // set 2: weight box suggests 40; typing reps alone fills it in
    expect(setIn(1, 'kg').placeholder).toBe('40');
    type(setIn(1, 'reps'), '7');
    expect(logged()[1]).toMatchObject({ kg: '40', reps: '7' });
    expect(q('.sheet-prog').textContent).toContain('2 of 16');
    expect(bench().querySelector('.ex-count').textContent).toBe('2/4');

    await settle(121000);
    expect(q('.rest').classList.contains('rang')).toBe(true);
    expect(q('#rest-time').textContent).toBe('Go');
    await settle(2700);
    expect(q('#rest-time').textContent).toBe('1:30');
    expect(q('.pace:not(.idle)')).not.toBeNull();

    // rest length chip
    btn('2:00', q('.rest')).click(); flushSync();
    expect(store.data.settings.rest).toBe(120);
    expect(q('#rest-time').textContent).toBe('2:00');

    // + add a set, then remove it
    btn('+ Add a set', bench()).click(); flushSync();
    expect(bench().querySelectorAll('.set')).toHaveLength(5);
    expect(bench().querySelectorAll('.set')[4].querySelector('.set-n').textContent).toContain('+5');
    bench().querySelector('.set-x').click(); flushSync();
    expect(bench().querySelectorAll('.set')).toHaveLength(4);

    // extra exercise for today only
    type(q('#new-ex'), 'Dips');
    btn('Add', q('.add-ex-row')).click(); flushSync();
    expect(q('.ex[data-ex="dips"]').classList.contains('open')).toBe(true);
    expect(q('.sheet-prog').textContent).toContain('of 19');
    btn('Add', q('.add-ex-row')).click(); flushSync();
    expect(q('.toast').textContent).toBe('Type the exercise name first');

    // cardio from inside the workout: Cycle counts down and saves itself
    btn('Cardio', q('.sheet-card')).click(); flushSync();
    expect(ui.gym).toBe('cardio');
    expect(q('.sheet-title').textContent).toBe('Cardio');
    btn('Cycle', q('.machs')).click(); flushSync();
    expect(q('.c-clock .muted').textContent).toBe('Counting down from 10:00');
    btn('Start', q('.c-actions')).click(); flushSync();
    await settle(5250); // the display updates every 250 ms
    expect(q('#c-time').textContent).toBe('9:55');
    btn('Pause', q('.c-actions')).click(); flushSync();
    await settle(5000);
    expect(q('#c-time').textContent).toBe('9:55');
    btn('Resume', q('.c-actions')).click(); flushSync();
    await settle(600000);
    expect(store.data.logs[day].cardio).toMatchObject({ name: 'Cycle', status: 'done', secs: 600 });
    expect(q('.toast').textContent).toBe('Cardio done: Cycle 10:00');
    expect(ui.gym).toBe('s2'); // back to the workout
    expect(q('.sheet-card .extra-card').textContent).toContain('Cycle, 10:00 done');

    // mark gym done: the checklist comes first
    btn('Mark gym done').click(); flushSync();
    const pack = q('.pack');
    expect(pack).not.toBeNull();
    expect(btn('7 still to pack', pack).disabled).toBe(true);
    qa('.pack input').forEach((c) => { c.checked = true; c.dispatchEvent(new Event('change', { bubbles: true })); });
    flushSync();
    btn('All packed', pack).click(); flushSync();
    await settle(700);
    expect(ui.gym).toBe(null);
    expect(q('#sheet').classList.contains('open')).toBe(false);
    expect(store.data.logs[day].marks.s2).toBe('done');
    expect(q('[data-bid="s2"]').className).toContain('st-done');

    // Extra workout card shows today's extras; Escape closes the sheet
    expect(q('.extra-card').textContent).toContain('1 exercise added');
    q('.extra-card').click(); flushSync();
    expect(q('.sheet-title').textContent).toBe('Extra workout');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle(400);
    expect(ui.gym).toBe(null);

    // a week later: last session and a suggested weight
    vi.setSystemTime(new Date(2026, 10, 23, 18, 30));
    ui.date = '2026-11-23'; flushSync();
    q('.block-main').click(); flushSync();
    q('.ex-head').click(); flushSync();
    expect(bench().querySelector('.last').textContent).toMatch(/^Last heavy session, (16 Nov|Nov 16): 40 kg × 8, 40 kg × 7$/);
    expect(bench().querySelector('.tip').textContent).toBe('Stay at 40 kg until you get 6 on every set');
    expect(setIn(0, 'kg').placeholder).toBe('40');
    // switch to the form range: its own history, target and tag
    bench().querySelector('.mode.form').click(); flushSync();
    expect(store.data.logs['2026-11-23'].mode['bench press']).toBe('form');
    expect(bench().querySelector('.ex-plan').textContent).toBe('4 × 8-10');
    expect(bench().querySelector('.last').textContent).toBe('First form session of this one.');
    expect(bench().querySelector('.ex-tag').textContent).toBe('Form');
    expect(setIn(0, 'reps').placeholder).toBe('10');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    await settle(400);

    // Settings editors
    q('.tab[data-view="settings"]').click(); await settle(800);
    const machines = () => qa('.k-mach').length;
    expect(machines()).toBe(3);
    btn('+ Add machine').click(); flushSync();
    expect(machines()).toBe(4);
    qa('.k-mach').at(-1).querySelector('.btn.danger').click(); flushSync();
    expect(machines()).toBe(3);
    const mon = qa('.k-plan')[0].querySelector('select');
    type(mon, 'cycle', 'change');
    expect(store.data.cardio.plan.mon).toEqual({ machine: 'cycle', min: 10 });
    const daily = q('label.row.small > input[type="checkbox"]');
    daily.checked = true; daily.dispatchEvent(new Event('change', { bubbles: true })); flushSync();
    expect(store.data.cardio.daily).toBe(true);
    type(q('#pack-list'), 'Bottle\nTowel\n\n');
    expect(store.data.settings.pack).toEqual(['Bottle', 'Towel']);
    expect(qa('.panel.wo')).toHaveLength(3);
    btn('+ Add workout').click(); flushSync();
    expect(qa('.panel.wo')).toHaveLength(4);
    btn('+ Add exercise', qa('.panel.wo').at(-1)).click(); flushSync();
    type(qa('.panel.wo').at(-1).querySelector('.wo-ex input'), 'Deadlift');
    expect(store.data.workouts.at(-1).exercises[0]).toEqual({ name: 'Deadlift', sets: 3, reps: '10' });
    unmount(app);
    vi.useRealTimers();
  });

  it('runs warmup on Start session, timed sets, rest rollover, session clock, and cardio in the circular dial', async () => {
    vi.useFakeTimers({ now: new Date(2026, 10, 17, 18, 30) }); // Tuesday 17 Nov (Pull: includes Plank 45 sec)
    localStorage.clear();
    document.body.innerHTML = '<div id="app"></div>';
    const { boot, ui, store, replace } = await import('./lib/store.svelte.js');
    const { SAMPLE } = await import('./lib/sample.js');
    const App = (await import('./App.svelte')).default;
    replace(structuredClone(SAMPLE));
    ui.view = 'today';
    ui.date = '2026-11-17';
    boot();
    const app = mount(App, { target: document.getElementById('app') });
    flushSync();
    await settle(4300);

    const gymBlock = qa('.block-main').find((el) => el.textContent.includes('Gym: Pull'));
    gymBlock.click(); flushSync();
    const day = '2026-11-17';

    // 1. Explicit "Start session" opens 5:00 Warmup circular dial without logging warmup to state
    btn('Start session', q('.pace.idle')).click(); flushSync();
    expect(q('.dial[data-kind="warm"]')).not.toBeNull();
    expect(q('.dial-name').textContent).toBe('Warmup');
    expect(q('.dial-time').textContent).toBe('5:00');
    expect(store.data.logs[day].warmup).toBeUndefined();

    // Hide dial → pill brings it back; skip warmup → tap session pace card for session dial
    q('.dial-close').click(); flushSync();
    expect(q('.dial')).toBeNull();
    expect(q('.rest-pill-open').textContent).toContain('Warmup');
    q('.rest-pill-open').click(); flushSync();
    expect(q('.dial[data-kind="warm"]')).not.toBeNull();
    btn('Skip warmup', q('.dial')).click(); flushSync();
    expect(q('.dial')).toBeNull();

    await settle(15000);
    q('.pace-dial-hit').click(); flushSync();
    expect(q('.dial[data-kind="session"]')).not.toBeNull();
    expect(q('.dial-name').textContent).toBe('Pull');
    expect(q('.dial-time').textContent).toBe('0:15');
    btn('Back to sets', q('.dial')).click(); flushSync();
    expect(q('.dial')).toBeNull();

    // 2. Timed set (Plank 45 sec) runs in circular dial, auto-logs, and rolls into Rest dial
    const plankHead = qa('.ex-head').find((el) => el.textContent.includes('Plank'));
    plankHead.click(); flushSync();
    const plank = () => q('.ex[data-ex="plank"]');
    btn('Start 45s timer', plank()).click(); flushSync();
    expect(q('.dial[data-kind="hold"]')).not.toBeNull();
    expect(q('.dial-name').textContent).toBe('Plank');
    expect(q('.dial-time').textContent).toBe('0:45');
    await settle(45250);
    expect(store.data.logs[day].gym.plank[0].reps).toBe('45');
    // Set 1 of 3 logged → Rest dial shows Plank (Set 2 of 3)
    expect(q('.dial[data-kind="rest"]')).not.toBeNull();
    expect(q('.dial-name').textContent).toBe('Plank');
    expect(q('.dial-sub').textContent).toContain('Set 2 of 3');

    // Finish remaining 2 sets of Plank → Rest dial rolls over to next unfinished exercise (Lat pulldown)
    btn('Skip rest', q('.dial')).click(); flushSync();
    btn('45s', plank()).click(); flushSync();
    btn('Skip rest', q('.dial')).click(); flushSync();
    btn('45s', plank()).click(); flushSync();
    expect(q('.dial[data-kind="rest"]')).not.toBeNull();
    expect(q('.dial-name').textContent).toBe('Lat pulldown');
    expect(q('.dial-sub').textContent).toContain('Up next · Set 1 of 4');
    btn('Skip rest', q('.dial')).click(); flushSync();

    // 3. Cardio opens circular dial with machine name in the center
    btn('Cardio', q('.sheet-card')).click(); flushSync();
    btn('Treadmill', q('.machs')).click(); flushSync();
    btn('Start', q('.c-actions')).click(); flushSync();
    expect(q('.dial[data-kind="cardio"]')).not.toBeNull();
    expect(q('.dial-name').textContent).toBe('Treadmill');
    await settle(3000);
    expect(q('.dial-time').textContent).toBe('0:03');
    btn('Finish', q('.dial')).click(); flushSync();
    expect(store.data.logs[day].cardio.name).toBe('Treadmill');

    unmount(app);
    vi.useRealTimers();
  });

  it('switches a gym day workout and loads a full workout onto a rest day without changing next week', async () => {
    vi.useFakeTimers({ now: new Date(2026, 10, 16, 18, 30) }); // Monday 16 Nov (Push)
    localStorage.clear();
    document.body.innerHTML = '<div id="app"></div>';
    const { boot, ui, store, replace } = await import('./lib/store.svelte.js');
    const { SAMPLE } = await import('./lib/sample.js');
    const App = (await import('./App.svelte')).default;
    replace(structuredClone(SAMPLE));
    ui.view = 'today';
    ui.date = '2026-11-16';
    boot();
    const app = mount(App, { target: document.getElementById('app') });
    flushSync();
    await settle(4300);

    // Open Monday's Push workout and switch to Legs
    q('.block-main').click(); flushSync();
    expect(q('.sheet-title').textContent).toBe('Push');
    btn('Switch', q('.sheet-top')).click(); flushSync();
    expect(q('.wo-switch')).not.toBeNull();
    btn('Legs', q('.wo-switch')).click(); flushSync();
    expect(q('.sheet-title').textContent).toBe('Legs');
    expect(q('.ex[data-ex="squat"]')).not.toBeNull();
    expect(store.data.logs['2026-11-16'].workout).toBe('legs');

    // Close sheet: Monday block reflects Legs, next Monday still shows Push
    q('.sheet-top button[aria-label="Close"]').click(); flushSync();
    await settle(350);
    expect(q('.open-wo').textContent).toContain('Legs · 4 exercises');
    ui.date = '2026-11-23'; flushSync();
    expect(q('.block-main').getAttribute('aria-label')).toBe('Open Push workout');

    // Step to Wednesday (rest day) and load Pull onto it
    ui.date = '2026-11-18'; flushSync();
    const extraCard = qa('.extra-card').find((el) => el.textContent.includes('Extra workout'));
    extraCard.click(); flushSync();
    expect(q('.wo-switch')).not.toBeNull();
    btn('Pull', q('.wo-switch')).click(); flushSync();
    expect(q('.sheet-title').textContent).toBe('Pull');
    expect(qa('.ex-name').map((x) => x.textContent)).toContain('Lat pulldown');
    q('.sheet-top button[aria-label="Close"]').click(); flushSync();
    await settle(350);
    expect(qa('.extra-card').at(-1).textContent).toContain('Pull');

    unmount(app);
    vi.useRealTimers();
  });
});
