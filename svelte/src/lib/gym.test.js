import { describe, it, expect } from 'vitest';
import { normalize } from './model.js';
import { dayStats } from './stats.js';
import * as g from './gym.js';

const make = () => normalize({
  categories: [{ id: 'gym', name: 'Gym', tracked: true }],
  schedule: { wed: [{ id: 'gb', start: '18:00', end: '19:00', title: 'Gym: Push', cat: 'gym' }] },
  workouts: [{ id: 'push', name: 'Push', exercises: [{ name: 'Bench Press', sets: 3, reps: '6-8' }, { name: 'Plank', sets: 2, reps: '45 sec' }] }],
  cardio: { daily: true, machines: [{ id: 'cy', name: 'Cycle', mode: 'down' }, { id: 'tr', name: 'Treadmill', mode: 'up' }], plan: { wed: { machine: 'tr', min: 15 } } },
  logs: {}
});
const D = '2026-11-18', T = '2026-11-18';

describe('workout helpers', () => {
  it('parses targets and keys', () => {
    expect(g.parseReps('6-8')).toEqual({ target: 8, unit: 'reps' });
    expect(g.parseReps('45 sec')).toEqual({ target: 45, unit: 's' });
    expect(g.exKey('  Bench   Press ')).toBe('bench press');
    expect(g.mmss(90)).toBe('1:30');
    expect(g.mins(3720)).toBe('1h 2m');
  });
  it('builds the sheet from the block workout plus extras', () => {
    const s = make();
    expect(g.sheetCtx(s, D, 'gb', T).name).toBe('Push');
    g.addExtra(s, D, 'Dips', '4', '12');
    const ctx = g.sheetCtx(s, D, 'gb', T);
    expect(ctx.exercises.map((e) => e.name)).toEqual(['Bench Press', 'Plank', 'Dips']);
    expect(ctx.exercises[2]).toMatchObject({ sets: 4, reps: '12', extra: true });
    expect(g.sheetCtx(s, D, 'free', T).exercises).toHaveLength(1);
    expect(g.sheetCtx(s, D, 'nope', T)).toBeNull();
    g.removeExtra(s, D, 'dips');
    expect(g.sheetCtx(s, D, 'free', T).exercises).toHaveLength(0);
    expect(g.knownExercises(s)).toEqual(['Bench Press', 'Plank']);
  });
  it('logs sets, times them, counts progress and handles extra sets', () => {
    const s = make();
    g.gymWrite(s, D, 'bench press', 0, 'kg', '40', { sesKey: 'gb', now: 1000 });
    expect(s.logs[D].sessions).toBeUndefined(); // weight alone does not start the clock
    g.gymWrite(s, D, 'bench press', 0, 'reps', '8', { sesKey: 'gb', now: 5000 });
    expect(s.logs[D].sessions.gb.start).toBe(5000);
    expect(s.logs[D].gym['bench press'][0]).toEqual({ kg: '40', reps: '8', at: 5000 });
    g.gymWrite(s, D, 'bench press', 3, 'reps', '', { sesKey: 'gb' }); // + add a set
    const ctx = g.sheetCtx(s, D, 'gb', T);
    expect(g.exStatus(s, D, ctx.exercises[0])).toEqual({ done: 1, total: 4 });
    expect(g.progress(s, D, ctx)).toEqual({ done: 1, total: 5 });
    g.deleteSet(s, D, 'bench press', 3);
    expect(g.setsFor(s, D, 'bench press', 3)).toHaveLength(3);
    g.gymWrite(s, D, 'bench press', 0, 'reps', '', { sesKey: 'gb' });
    expect(s.logs[D].gym['bench press'][0].at).toBeUndefined();
  });
  it('suggests weight from the last session', () => {
    const s = make();
    const ex = { name: 'Bench Press', sets: 3, reps: '6-8' };
    s.logs['2026-11-11'] = { marks: {}, note: '', gym: { 'bench press': [{ kg: '40', reps: '8' }, { kg: '40', reps: '8' }, { kg: '40', reps: '8' }] } };
    const last = g.lastSession(s, 'bench press', D);
    expect(last.date).toBe('2026-11-11');
    expect(g.suggestion(ex, last)).toBe('Try 42.5 kg');
    s.logs['2026-11-11'].gym['bench press'][2].reps = '6';
    expect(g.suggestion(ex, g.lastSession(s, 'bench press', D))).toBe('Stay at 40 kg until you hit 8 on every set');
    expect(g.suggestion({ name: 'Plank', sets: 2, reps: '45 sec' }, { sets: [{ reps: '45' }, { reps: '50' }] })).toBe('Hold 50 s this time');
    expect(g.lastSession(s, 'bench press', '2026-11-11')).toBeNull();
  });
  it('works out pace against the block length', () => {
    const s = make();
    const ctx = g.sheetCtx(s, D, 'gb', T);
    const t0 = 1_000_000;
    g.startSession(s, D, 'gb', t0);
    g.gymWrite(s, D, 'bench press', 0, 'reps', '8', { sesKey: 'gb', now: t0 + 120_000 });
    g.gymWrite(s, D, 'bench press', 1, 'reps', '8', { sesKey: 'gb', now: t0 + 240_000 }); // 2 min gap: fine at 90 s rest + 60 s slack
    g.gymWrite(s, D, 'bench press', 2, 'reps', '8', { sesKey: 'gb', now: t0 + 600_000 }); // 6 min gap: slow
    const p = g.paceInfo(s, D, ctx, 'gb', t0 + 600_000);
    expect(p).toMatchObject({ allotted: 3600, elapsed: 600, done: 3, left: 2, avg: 200, projected: 1000, slowN: 1, wasted: 270 });
    expect(g.paceStatus(p)).toEqual({ cls: 'ok', text: 'On pace, about 43:20 to spare' });
    expect(g.paceStatus({ ...p, elapsed: 3700 }).text).toBe('1:40 over your slot');
  });
});

describe('cardio', () => {
  it('starts from the day plan and saves with a status', () => {
    const s = make();
    const c = g.newCardio(s, D);
    expect(c).toMatchObject({ machine: 'tr', goal: 900, running: false });
    expect(g.newCardio(s, '2026-11-19')).toMatchObject({ machine: 'cy', goal: 600 });
    expect(g.saveCardioLog(s, c, 900)).toMatchObject({ name: 'Treadmill', status: 'done', secs: 900 });
    expect(g.cardioStatus(500, 900)).toBe('partial');
    expect(g.cardioStatus(100, 900)).toBe('missed');
    expect(g.newCardio(s, D).machine).toBe('tr');
  });
  it('edits machines and the weekly plan', () => {
    const s = make();
    g.addMachine(s);
    expect(s.cardio.machines).toHaveLength(3);
    g.setPlanMachine(s, 'mon', 'cy');
    g.setPlanMinutes(s, 'mon', 500);
    expect(s.cardio.plan.mon).toEqual({ machine: 'cy', min: 180 });
    g.deleteMachine(s, 0);
    expect(s.cardio.plan.mon).toBeUndefined();
    expect(s.cardio.plan.wed.machine).toBe('tr');
    g.setPlanMachine(s, 'wed', '');
    expect(s.cardio.plan.wed).toBeUndefined();
  });
});

describe('heavy vs form rep ranges', () => {
  const D = '2026-11-20';
  const curl = { name: 'Barbell curl', sets: 3, reps: '10-12', heavy: '6-8' };
  const push1 = { name: 'Single-arm cable pushdown', sets: 3, reps: '12-15', form: true };
  const day = (mode, sets) => ({ gym: { 'barbell curl': sets }, ...(mode ? { mode: { 'barbell curl': mode } } : {}), marks: {}, note: '' });

  it('picks the range per mode and remembers the last mode used', () => {
    const s = { logs: {} };
    expect(g.modeOf(s, D, curl)).toBe('heavy'); // default
    expect(g.repsFor(curl, 'heavy')).toBe('6-8');
    expect(g.repsFor(curl, 'form')).toBe('10-12');
    expect(g.repsFor(push1, 'heavy')).toBe('12-15'); // no heavy range: always the usual one
    g.setMode(s, '2026-11-13', 'barbell curl', 'form');
    expect(g.modeOf(s, D, curl)).toBe('form');
    g.setMode(s, D, 'barbell curl', 'heavy');
    expect(g.modeOf(s, D, curl)).toBe('heavy');
    expect(g.modeOf(s, D, push1)).toBe('form');
    expect(g.modeOf(s, D, { name: 'x', sets: 3, reps: '10' })).toBe('normal');
  });

  it('heavy and form sessions keep separate history (old untagged days count as form)', () => {
    const s = { logs: {
      '2026-11-06': day(null, [{ kg: 15, reps: 12 }, { kg: 15, reps: 12 }, { kg: 15, reps: 12 }]),
      '2026-11-13': day('heavy', [{ kg: 25, reps: 8 }, { kg: 25, reps: 8 }, { kg: 25, reps: 7 }])
    } };
    const heavyLast = g.lastSession(s, 'barbell curl', D, 'heavy');
    const formLast = g.lastSession(s, 'barbell curl', D, 'form');
    expect(heavyLast.date).toBe('2026-11-13');
    expect(formLast.date).toBe('2026-11-06');
    expect(g.suggestion(curl, heavyLast, 'heavy')).toBe('Stay at 25 kg until you get 8 on every set');
    expect(g.suggestion(curl, formLast, 'form')).toBe('Try 17.5 kg, same slow form');
  });

  it('form-first moves progress in small steps and favour range over load', () => {
    const hit = { sets: [{ kg: 5, reps: 15 }, { kg: 5, reps: 15 }, { kg: 5, reps: 15 }] };
    const miss = { sets: [{ kg: 5, reps: 15 }, { kg: 5, reps: 11 }, { kg: 5, reps: 10 }] };
    expect(g.suggestion(push1, hit, 'form')).toBe('Try 6 kg, same slow form');
    expect(g.suggestion(push1, miss, 'form')).toBe('Stay at 5 kg. Full range and a slow lowering beat more weight');
    expect(g.stepFor({ ...push1, step: 0.5 })).toBe(0.5);
  });
});


import { KG_PRESETS, repButtons, secButtons, kgList, addCustomKg, activeExercise } from './gym.js';
describe('quick-pick presets', () => {
  it('weights run 2.5 to 50 in 2.5 kg steps', () => {
    expect(KG_PRESETS[0]).toBe(2.5);
    expect(KG_PRESETS[1]).toBe(5);
    expect(KG_PRESETS.at(-1)).toBe(50);
    expect(KG_PRESETS).toHaveLength(20);
  });
  it('rep buttons go to 10, or 15 when the target is above 10, none for timed holds', () => {
    expect(repButtons(8, 'reps')).toHaveLength(10);
    expect(repButtons(10, 'reps')).toHaveLength(10);
    expect(repButtons(12, 'reps')).toHaveLength(15);
    expect(repButtons(null, 'reps')).toHaveLength(10);
    expect(repButtons(30, 's')).toEqual([]);
    expect(secButtons(45)[0]).toBe(10);
    expect(secButtons(45)).toContain(45);
    expect(secButtons(45).at(-1)).toBe(65);
  });
  it('picks the current exercise during rest and moves to the next when finished', () => {
    const s = make();
    const ctx = g.sheetCtx(s, D, 'gb', T);
    g.gymWrite(s, D, 'bench press', 0, 'reps', '8');
    expect(activeExercise(s, D, ctx, 'bench press')).toEqual({
      name: 'Bench Press', sub: 'Set 2 of 3', next: false, key: 'bench press'
    });
    g.gymWrite(s, D, 'bench press', 1, 'reps', '8');
    g.gymWrite(s, D, 'bench press', 2, 'reps', '8');
    expect(activeExercise(s, D, ctx, 'bench press')).toEqual({
      name: 'Plank', sub: 'Up next · Set 1 of 2', next: true, key: 'plank'
    });
    g.gymWrite(s, D, 'plank', 0, 'reps', '45');
    g.gymWrite(s, D, 'plank', 1, 'reps', '45');
    expect(activeExercise(s, D, ctx, 'plank')).toEqual({
      name: 'Plank', sub: 'All sets logged', next: false, key: 'plank'
    });
  });
  it('custom weights are kept, sorted into the list, and not duplicated', () => {
    const s = { settings: {} };
    expect(addCustomKg(s, '62.5')).toBe(62.5);
    expect(addCustomKg(s, '1.25')).toBe(1.25);
    expect(addCustomKg(s, '62.5')).toBe(62.5);
    expect(addCustomKg(s, '10')).toBe(10);
    expect(addCustomKg(s, '-3')).toBe(null);
    expect(s.settings.kgCustom).toEqual([62.5, 1.25]);
    const l = kgList(s);
    expect(l[0]).toBe(1.25);
    expect(l.at(-1)).toBe(62.5);
    expect(l).toHaveLength(22);
  });
});

describe('switchable gym days', () => {
  it('switches a gym day without altering the schedule and loads workouts onto rest days', () => {
    const s = make();
    s.workouts.push({ id: 'legs', name: 'Legs', exercises: [{ name: 'Squat', sets: 4, reps: '8' }] });
    const restDay = '2026-11-19'; // Thursday: no gym block
    // Gym day: defaults to Push
    expect(g.sheetCtx(s, D, 'gb', D)).toMatchObject({ name: 'Push', workoutId: 'push', scheduledId: 'push', switched: false });
    // Switch Wednesday to Legs
    g.setDayWorkout(s, D, 'legs', 'push');
    expect(s.logs[D].workout).toBe('legs');
    expect(g.sheetCtx(s, D, 'gb', D)).toMatchObject({ name: 'Legs', workoutId: 'legs', scheduledId: 'push', switched: true });
    expect(g.sheetCtx(s, D, 'gb', D).exercises.map((e) => e.name)).toEqual(['Squat']);
    // Next Wednesday is untouched
    expect(g.sheetCtx(s, '2026-11-25', 'gb', '2026-11-25')).toMatchObject({ name: 'Push', switched: false });
    // Switching back to planned clears the override
    g.setDayWorkout(s, D, 'push', 'push');
    expect(s.logs[D].workout).toBeUndefined();

    // Rest day: load Push onto 'free' without affecting the day's score
    const beforePct = dayStats(s, restDay, { today: restDay, now: 1200 }).pct;
    g.setDayWorkout(s, restDay, 'push');
    expect(g.dayWorkout(s, restDay, null)?.id).toBe('push');
    expect(g.sheetCtx(s, restDay, 'free', restDay)).toMatchObject({ name: 'Push', workoutId: 'push', scheduledId: null, switched: true });
    expect(dayStats(s, restDay, { today: restDay, now: 1200 }).pct).toBe(beforePct);
    g.setDayWorkout(s, restDay, null);
    expect(g.dayWorkout(s, restDay, null)).toBeNull();
  });
});
