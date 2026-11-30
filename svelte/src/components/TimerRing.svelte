<script>
  import { store, ui, save } from '../lib/store.svelte.js';
  import { catOf } from '../lib/model.js';
  import { dayKey, fromIso } from '../lib/dates.js';
  import { clock } from '../lib/stats.js';
  import {
    REST_CHOICES, restLen, mmss, hms, mins, machineOf,
    sheetCtx, sessionOf, paceInfo, paceStatus, progress
  } from '../lib/gym.js';
  import {
    live, dial, warm, warmRunning, moreWarmup, stopWarmup,
    hold, holdLeft, toggleHold, finishHold, cancelHold,
    rest, restRunning, moreRest, stopRest, setRestLen,
    cardio, cardioElapsed, cardioSession, toggleCardio, saveCardio, resetCardio,
    hideDial
  } from '../lib/gymui.svelte.js';
  import { catColor, dayColor, cardioColor } from '../lib/theme.svelte.js';

  const R = 122;
  const CIRC = 2 * Math.PI * R;

  const st = $derived(store.data);
  const sesKey = $derived(ui.gym && ui.gym !== 'cardio' ? ui.gym : 'free');
  const ctx = $derived(ui.gym && ui.gym !== 'cardio' ? sheetCtx(st, ui.date, sesKey, clock().today) : null);
  const baseColor = $derived(
    dial.kind === 'cardio'
      ? cardioColor()
      : ctx?.b
        ? catColor(catOf(st, ctx.b.cat)?.color)
        : dayColor(dayKey(fromIso(ui.date)))
  );

  // Compute display state for whichever timer is open in the full-screen dial.
  const view = $derived.by(() => {
    if (!dial.open || !dial.kind) return null;

    if (dial.kind === 'warm') {
      const on = warmRunning();
      if (!on && !warm.rang) return null;
      const left = on ? Math.max(0, (warm.end - live.now) / 1000) : 0;
      return {
        kind: 'warm',
        tag: 'Warmup',
        name: 'Warmup',
        time: warm.rang ? 'Go' : mmss(Math.ceil(left)),
        sub: warm.rang ? 'Warmup done · hit your first set' : 'Session started · loosen up',
        frac: warm.rang ? 1 : warm.total ? Math.max(0, Math.min(1, left / warm.total)) : 0,
        rang: warm.rang,
        accent: 'var(--amber)'
      };
    }

    if (dial.kind === 'hold') {
      if (!hold.active) return null;
      const left = holdLeft();
      return {
        kind: 'hold',
        tag: hold.running ? 'Timed set' : 'Paused',
        name: hold.name,
        time: mmss(Math.ceil(left)),
        sub: [hold.sub, hold.kg ? `${+hold.kg} kg` : ''].filter(Boolean).join(' · '),
        frac: hold.total ? Math.max(0, Math.min(1, left / hold.total)) : 0,
        rang: false,
        accent: baseColor
      };
    }

    if (dial.kind === 'rest') {
      const on = restRunning();
      if (!on && !rest.rang) return null;
      const left = on ? Math.max(0, (rest.end - live.now) / 1000) : 0;
      return {
        kind: 'rest',
        tag: 'Rest',
        name: rest.label || ctx?.name || 'Rest',
        time: rest.rang ? 'Go' : mmss(Math.ceil(left)),
        sub: rest.rang ? 'Next set!' : rest.sub,
        frac: rest.rang ? 1 : rest.total ? Math.max(0, Math.min(1, left / rest.total)) : 0,
        rang: rest.rang,
        accent: rest.rang ? 'var(--mint)' : baseColor
      };
    }

    if (dial.kind === 'session') {
      const ses = sessionOf(st, ui.date, sesKey);
      const p = ctx && ses ? paceInfo(st, ui.date, ctx, sesKey, live.now) : null;
      if (!p) return null;
      const ps = paceStatus(p);
      const prog = progress(st, ui.date, ctx);
      const cap = p.allotted || 3600;
      return {
        kind: 'session',
        tag: p.ended ? 'Session ended' : 'Workout time',
        name: ctx.name,
        time: hms(p.elapsed),
        sub: `${prog.done} of ${prog.total} sets${p.allotted ? ` · slot ${mins(p.allotted)}` : ''} · ${ps.text}`,
        frac: Math.max(0, Math.min(1, p.elapsed / cap)),
        rang: false,
        ended: p.ended,
        accent: ps.cls === 'over' ? 'var(--coral)' : ps.cls === 'warn' ? 'var(--amber)' : 'var(--mint)'
      };
    }

    if (dial.kind === 'cardio') {
      const s = cardio.s;
      if (!s) return null;
      const m = machineOf(st, s.machine);
      const el = cardioElapsed();
      const down = m?.mode === 'down';
      const shown = down ? Math.ceil(Math.max(0, s.goal - el)) : Math.floor(el);
      const reached = el >= s.goal;
      return {
        kind: 'cardio',
        tag: s.running ? 'Cardio' : 'Cardio paused',
        name: m?.name || 'Cardio',
        time: mmss(shown),
        sub: reached ? `Goal ${mmss(s.goal)} reached` : down ? `Counting down · ${mmss(s.goal)}` : `Goal ${mmss(s.goal)}`,
        frac: s.goal ? Math.max(0, Math.min(1, down ? (s.goal - el) / s.goal : el / s.goal)) : 0,
        rang: reached,
        running: s.running,
        accent: reached ? 'var(--mint)' : cardioColor()
      };
    }

    return null;
  });

  function endSession() {
    const ses = st.logs[ui.date]?.sessions?.[sesKey];
    if (!ses) return;
    if (ses.end) delete ses.end;
    else ses.end = Date.now();
    save();
  }
  function resetCardioFromDial() {
    if (!confirm('Reset the timer? The time so far is not saved.')) return;
    resetCardio();
    cardioSession();
  }
</script>

{#if view}
  <div class="dial" class:rang={view.rang} data-kind={view.kind} role="dialog" aria-modal="true" aria-label="{view.tag}: {view.name}" style:--dc={view.accent}>
    <div class="dial-top">
      <span class="dial-tag">{view.tag}</span>
      <button class="nav-btn dial-close" onclick={hideDial} aria-label="Hide timer">✕</button>
    </div>

    <div class="dial-stage">
      <svg class="dial-svg" viewBox="0 0 280 280" aria-hidden="true">
        <circle class="dial-track" cx="140" cy="140" r={R} />
        <circle
          class="dial-arc"
          cx="140"
          cy="140"
          r={R}
          stroke-dasharray={CIRC}
          stroke-dashoffset={CIRC * (1 - view.frac)}
        />
      </svg>
      <div class="dial-mid">
        <div class="dial-name">{view.name}</div>
        <div class="dial-time">{view.time}</div>
        {#if view.sub}<div class="dial-sub">{view.sub}</div>{/if}
      </div>
    </div>

    <div class="dial-controls">
      {#if view.kind === 'warm'}
        <div class="dial-chips">
          <button class="chip-btn" onclick={() => moreWarmup(60)}>+1 min</button>
          <button class="chip-btn go" onclick={stopWarmup}>Skip warmup</button>
        </div>
      {:else if view.kind === 'hold'}
        <div class="dial-chips">
          <button class="chip-btn" onclick={toggleHold}>{hold.running ? 'Pause' : 'Resume'}</button>
          <button class="chip-btn go" onclick={() => finishHold()}>Log set</button>
          <button class="chip-btn" onclick={cancelHold}>Cancel</button>
        </div>
      {:else if view.kind === 'rest'}
        <div class="dial-chips">
          {#each REST_CHOICES as sec}
            <button class="chip-btn" class:sel={restLen(st) === sec} onclick={() => setRestLen(sec)}>{mmss(sec)}</button>
          {/each}
          <button class="chip-btn" onclick={moreRest}>+15 s</button>
        </div>
        <button class="btn primary dial-main" onclick={stopRest}>{view.rang ? 'Done' : 'Skip rest'}</button>
      {:else if view.kind === 'session'}
        <div class="dial-chips">
          <button class="chip-btn" onclick={endSession}>{view.ended ? 'Resume session' : 'End session'}</button>
          <button class="chip-btn go" onclick={hideDial}>Back to sets</button>
        </div>
      {:else if view.kind === 'cardio'}
        <div class="dial-chips">
          <button class="chip-btn go" onclick={toggleCardio}>{view.running ? 'Pause' : 'Resume'}</button>
          <button class="chip-btn" onclick={() => saveCardio(cardioElapsed())}>Finish &amp; save</button>
          <button class="chip-btn" onclick={resetCardioFromDial}>Reset</button>
        </div>
      {/if}
    </div>
  </div>
{/if}
