// @vitest-environment jsdom
import { describe, it, expect, vi, beforeAll } from 'vitest';
import { mount, flushSync } from 'svelte';

beforeAll(() => {
  window.matchMedia = (q) => ({ matches: false, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} });
  HTMLCanvasElement.prototype.getContext = () => null;
  globalThis.CSS = globalThis.CSS || {};
  CSS.escape = CSS.escape || ((v) => String(v).replace(/"/g, '\\"'));
});

const q = (s, r = document) => r.querySelector(s);
const qa = (s, r = document) => [...r.querySelectorAll(s)];
const tap = (el) => { el.click(); flushSync(); };

describe('gym quick pick', () => {
  it('tap a weight then reps to log a set; custom weights stay in the list', async () => {
    vi.useFakeTimers({ now: new Date(2026, 10, 16, 18, 30) });
    localStorage.clear();
    document.body.innerHTML = '<div id="app"></div>';
    const { boot, store } = await import('./lib/store.svelte.js');
    const App = (await import('./App.svelte')).default;
    boot();
    mount(App, { target: document.getElementById('app') });
    flushSync();
    await vi.advanceTimersByTimeAsync(4300); flushSync();

    tap(q('.block-main'));
    tap(q('.ex-head'));
    const bench = () => q('.ex[data-ex="bench press"]');
    const kgBtns = () => qa('.qp-w', bench());
    expect(kgBtns().map((b) => parseFloat(b.textContent)).slice(0, 3)).toEqual([2.5, 5, 7.5]);
    expect(parseFloat(kgBtns().at(-1).textContent)).toBe(50);
    expect(qa('.qp-r', bench())).toHaveLength(10); // heavy 4-6 → 1-10
    expect(q('.qp-head', bench()).textContent).toContain('Set 1');
    expect(q('.qp', bench()).previousElementSibling.dataset.set).toBe('0'); // sits right under set 1

    tap(kgBtns().find((b) => parseFloat(b.textContent) === 40));
    tap(qa('.qp-r', bench())[5]); // 6 reps
    const day = '2026-11-16';
    expect(store.data.logs[day].gym['bench press'][0]).toMatchObject({ kg: '40', reps: '6' });
    expect(q('.qp-head', bench()).textContent).toContain('Set 2');
    expect(q('.qp', bench()).previousElementSibling.dataset.set).toBe('1');
    expect(q('#rest')?.classList.contains('on') ?? true).toBe(true);

    // Custom weight
    const inp = q('.qp-custom input', bench());
    inp.value = '41.25'; inp.dispatchEvent(new Event('input', { bubbles: true })); flushSync();
    tap(q('.qp-custom button', bench()));
    expect(store.data.settings.kgCustom).toEqual([41.25]);
    expect(store.data.logs[day].gym['bench press'][1].kg).toBe('41.25');
    expect(q('.qp-w.sel', bench()).textContent).toContain('41.25');

    // Form range 8-10 still 1-10; an exercise past 10 reps gets 1-15
    tap(q('.mode.form', bench()));
    expect(qa('.qp-r', bench())).toHaveLength(10);
    vi.useRealTimers();
  });
});
