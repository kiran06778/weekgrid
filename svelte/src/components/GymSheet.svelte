<script>
  import { tick } from 'svelte';
  import { fromIso, dayKey, fmtDate, shortDate } from '../lib/dates.js';
  import { catOf, logFor } from '../lib/model.js';
  import { clock } from '../lib/stats.js';
  import {
    sheetCtx, exKey, parseReps, planned, setsFor, filled, lastSession, suggestion, exStatus, progress, activeExercise,
    setDayWorkout, gymWrite, deleteSet, addExtra, removeExtra, knownExercises, gaps, restLen, packList, fmtKg, mmss, SLACK,
    hasModes, modeOf, setMode, repsFor, HEAVY_REST, repButtons, secButtons, kgList, addCustomKg
  } from '../lib/gym.js';
  import { store, ui, save, say } from '../lib/store.svelte.js';
  import { sheet, closeGym, finishGym, startRest, startHold, openCardioFrom } from '../lib/gymui.svelte.js';
  import { catColor, dayColor } from '../lib/theme.svelte.js';
  import Pace from './Pace.svelte';
  import RestBar from './RestBar.svelte';
  import CardioCard from './CardioCard.svelte';

  const s = $derived(store.data);
  const at = $derived(clock());
  const sesKey = $derived(ui.gym || 'free');
  const ctx = $derived(sheetCtx(s, ui.date, ui.gym, at.today));
  const b = $derived(ctx?.b);
  const c = $derived(b ? catColor(catOf(s, b.cat)?.color) : dayColor(dayKey(fromIso(ui.date))));
  const prog = $derived(ctx ? progress(s, ui.date, ctx) : { done: 0, total: 0 });
  const timing = $derived(ctx ? gaps(s, ui.date, ctx, sesKey) : { tl: [], m: {} });
  const firstSet = $derived(timing.tl[0] ? `${timing.tl[0].key}|${timing.tl[0].j}` : '');
  const isDone = $derived(Boolean(b && logFor(s, ui.date).marks?.[b.id] === 'done'));
  const known = $derived(knownExercises(s));
  let switching = $state(false);
  $effect(() => { ui.gym; ui.date; switching = false; });
  const showSwitcher = $derived(
    Boolean((s.workouts || []).length) &&
      (switching || Boolean(ctx && !b && !ctx.workoutId && !ctx.exercises.length))
  );
  function pickWorkout(workoutId) {
    setDayWorkout(s, ui.date, workoutId, ctx?.scheduledId || null);
    save();
    sheet.openEx = null;
    switching = false;
  }

  // Everything one exercise row needs.
  function view(ex) {
    const key = exKey(ex.name);
    const mode = modeOf(s, ui.date, ex);
    const repsNow = repsFor(ex, mode);
    const { target, unit } = parseReps(repsNow);
    const last = lastSession(s, key, ui.date, hasModes(ex) ? mode : null);
    const tip = suggestion(ex, last, mode);
    return {
      key, mode, repsNow, target, unit, last, tip, modes: hasModes(ex),
      st: exStatus(s, ui.date, ex),
      sugKg: (tip && /^Try ([\d.]+) kg/.exec(tip)?.[1]) || '',
      lastKg: last ? Math.max(0, ...last.sets.map((x) => Number(x.kg) || 0)) : 0,
      sets: setsFor(s, ui.date, key, planned(ex))
    };
  }
  function pickMode(v, mode) {
    if (v.mode === mode) return;
    setMode(s, ui.date, v.key, mode);
    save();
  }
  // Heavy sets need longer to recover
  const restFor = (v) => (v.mode === 'heavy' ? Math.max(restLen(s), HEAVY_REST) : restLen(s));

  function restAfter(v) {
    const nxt = activeExercise(s, ui.date, ctx, v.key, sheet.openEx);
    if (nxt.next && sheet.openEx === v.key && nxt.key) sheet.openEx = nxt.key;
    return nxt;
  }

  const hint = (v, j) => String((j && v.sets[j - 1].kg) || v.sugKg || v.lastKg || '');

  // Logging a set records which range it was done in, so next time compares like with like.
  function pin(v) {
    if (v.modes && !s.logs[ui.date]?.mode?.[v.key]) setMode(s, ui.date, v.key, v.mode);
  }

  function kg(v, j, e) {
    if (Number(e.currentTarget.value) < 0) e.currentTarget.value = '';
    gymWrite(s, ui.date, v.key, j, 'kg', e.currentTarget.value);
    pin(v);
    save();
  }
  function reps(v, j, e) {
    const el = e.currentTarget;
    if (Number(el.value) < 0) el.value = '';
    gymWrite(s, ui.date, v.key, j, 'reps', el.value, { sesKey });
    pin(v);
    // Typing reps with the weight left blank uses the weight suggested in the box
    const kgNow = s.logs[ui.date]?.gym?.[v.key]?.[j]?.kg;
    if (el.value !== '' && (kgNow === undefined || kgNow === '') && hint(v, j)) gymWrite(s, ui.date, v.key, j, 'kg', hint(v, j));
    save();
  }

  // ---- Quick pick: tap a weight, then tap reps ----
  const kgs = $derived(kgList(s));
  let pick = $state({}); // exercise key → set index being filled by the quick pick
  let customKg = $state('');
  function activeSet(v) {
    const j = pick[v.key];
    if (j !== undefined && j < v.sets.length) return j;
    const free = v.sets.findIndex((x) => !filled(x));
    return free === -1 ? v.sets.length - 1 : free;
  }
  function pickKg(v, j, w) {
    gymWrite(s, ui.date, v.key, j, 'kg', String(w));
    pick[v.key] = j;
    pin(v);
    save();
  }
  function pickReps(v, j, r) {
    gymWrite(s, ui.date, v.key, j, 'reps', String(r), { sesKey });
    const kgNow = s.logs[ui.date]?.gym?.[v.key]?.[j]?.kg;
    if ((kgNow === undefined || kgNow === '') && hint(v, j)) gymWrite(s, ui.date, v.key, j, 'kg', hint(v, j));
    pin(v);
    save();
    delete pick[v.key]; // move on to the next empty set
    navigator.vibrate?.(15);
    startRest(restFor(v), restAfter(v));
  }
  function runTimedSet(v, j, exName) {
    const secs = v.target || 30;
    const curKg = s.logs[ui.date]?.gym?.[v.key]?.[j]?.kg || hint(v, j) || '';
    startHold({
      secs,
      name: exName,
      sub: `Set ${j + 1} of ${v.sets.length} · ${secs}s target`,
      kg: curKg,
      onDone: (doneSecs) => {
        gymWrite(s, ui.date, v.key, j, 'reps', String(doneSecs), { sesKey });
        const kgNow = s.logs[ui.date]?.gym?.[v.key]?.[j]?.kg;
        if ((kgNow === undefined || kgNow === '') && hint(v, j)) gymWrite(s, ui.date, v.key, j, 'kg', hint(v, j));
        pin(v);
        save();
        delete pick[v.key];
        startRest(restFor(v), restAfter(v));
      }
    });
  }
  function addKg(v, j) {
    const n = addCustomKg(s, customKg);
    if (n === null) { say('Type a weight above 0'); return; }
    customKg = '';
    pickKg(v, j, n);
  }
  // Keeps the chosen (or suggested) weight in view in the scrolling list
  function centre(node) {
    const go = () => {
      const el = node.querySelector('.sel') || node.querySelector('.near');
      if (el) node.scrollTop = el.offsetTop - node.clientHeight / 2 + el.offsetHeight / 2;
    };
    go();
    return { update: go };
  }

  async function addSet(v) {
    gymWrite(s, ui.date, v.key, v.sets.length, 'reps', '');
    save();
    await tick();
    [...document.querySelectorAll(`.ex[data-ex="${CSS.escape(v.key)}"] .set`)].pop()?.querySelector('input')?.focus();
  }

  let nName = $state(''), nSets = $state(3), nReps = $state('10');
  function addEx() {
    const name = nName.trim();
    if (!name) { say('Type the exercise name first'); document.getElementById('new-ex')?.focus(); return; }
    if (ctx.exercises.some((x) => exKey(x.name) === exKey(name))) { say('That exercise is already in this workout'); return; }
    addExtra(s, ui.date, name, nSets, nReps);
    save();
    sheet.openEx = exKey(name);
    nName = '';
  }
  function delEx(key) {
    if (!confirm('Remove this exercise and its logged sets from today?')) return;
    removeExtra(s, ui.date, key);
    save();
  }

  // Leaving the gym: a checklist first, so nothing gets left behind.
  let packed = $state([]);
  const items = $derived(packList(s));
  const leftToPack = $derived(items.length - packed.filter(Boolean).length);
  function finish() {
    if (items.length && !sheet.pack) { packed = items.map(() => false); sheet.pack = true; return; }
    finishGym(b.id, ui.date);
  }
  $effect(() => { if (sheet.pack && leftToPack === 0) navigator.vibrate?.(40); });
</script>

{#if ctx}
  <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
  <div class="sheet-back" onclick={() => closeGym()}></div>
  <div class="sheet-card" role="dialog" aria-modal="true" aria-label={ctx.name} style:--c={c}>
    <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
    <div class="grab" onclick={() => closeGym()}></div>
    <div class="sheet-top">
      <div><div class="sheet-title">{ctx.name}</div><div class="muted small">{fmtDate(fromIso(ui.date))}{ctx.switched ? ' · switched for today' : ''}</div></div>
      <div class="sheet-top-actions">
        {#if (s.workouts || []).length}
          <button class="chip-btn switch-btn" class:sel={switching} onclick={() => (switching = !switching)}>Switch</button>
        {/if}
        <button class="nav-btn" onclick={() => closeGym()} aria-label="Close">✕</button>
      </div>
    </div>

    {#if showSwitcher}
      <div class="wo-switch">
        <div class="wo-switch-head">
          <b>Switch workout for this day</b>
          <span class="muted small">Only changes this day — your weekly timetable stays untouched.</span>
        </div>
        <div class="wo-switch-chips">
          {#each s.workouts as wk (wk.id)}
            <button class="chip-btn" class:sel={ctx.workoutId === wk.id} onclick={() => pickWorkout(wk.id)}>
              {wk.name}{wk.id === ctx.scheduledId ? ' (planned)' : ''}
            </button>
          {/each}
          {#if !b && ctx.workoutId}
            <button class="chip-btn" onclick={() => pickWorkout(null)}>Extra only</button>
          {/if}
        </div>
      </div>
    {/if}

    <Pace {ctx} {sesKey} />

    <div class="sheet-prog"><span id="gym-done">{prog.done}</span> of {prog.total} sets logged
      <div class="cat-track"><div class="cat-fill" id="gym-fill" style:--w="{prog.total ? Math.round((prog.done / prog.total) * 100) : 0}%" style:--c={c}></div></div>
    </div>

    <div class="exs">
      {#each ctx.exercises as ex, i (exKey(ex.name))}
        {@const v = view(ex)}
        {@const open = sheet.openEx === v.key}
        <div class="ex" class:open class:complete={v.st.done >= planned(ex)} data-ex={v.key} style:--i={i}>
          <button class="ex-head" onclick={() => (sheet.openEx = open ? null : v.key)} aria-expanded={open}>
            <span class="ex-name">{ex.name}{#if v.mode === 'heavy'}<i class="ex-tag heavy">Heavy</i>{:else if ex.form || v.mode === 'form' && hasModes(ex)}<i class="ex-tag form">Form</i>{/if}</span>
            <span class="ex-plan">{ex.sets} × {v.repsNow}</span>
            <span class="ex-count"><b>{v.st.done}</b>/{v.st.total}</span>
          </button>
          <div class="ex-body"><div class="ex-in">
            {#if hasModes(ex)}
              <div class="modes" role="radiogroup" aria-label="Rep range for {ex.name}">
                <button class="mode heavy" class:sel={v.mode === 'heavy'} role="radio" aria-checked={v.mode === 'heavy'} onclick={() => pickMode(v, 'heavy')}>
                  <b>Heavy · {ex.heavy}</b><span>Fewer reps, more weight, 2 min rest</span>
                </button>
                <button class="mode form" class:sel={v.mode === 'form'} role="radio" aria-checked={v.mode === 'form'} onclick={() => pickMode(v, 'form')}>
                  <b>Form · {ex.reps}</b><span>Usual range, controlled, lighter</span>
                </button>
              </div>
            {:else if ex.form}
              <div class="form-note">Form first: light weight is fine. Full range beats heavy.</div>
            {/if}
            {#if ex.cue}<div class="cue">{ex.cue}</div>{/if}
            {#if v.last}
              <div class="last">Last {v.mode === 'heavy' ? 'heavy' : hasModes(ex) ? 'form' : ''} session, {shortDate(fromIso(v.last.date))}: {v.last.sets.map((x) => `${fmtKg(x.kg)} × ${x.reps}`).join(', ')}</div>
            {:else}
              <div class="last">{hasModes(ex) ? `First ${v.mode} session of this one.` : 'First time logging this one.'}</div>
            {/if}
            {#if v.tip}<div class="tip">{v.tip}</div>{/if}
            <div class="sets">
              {#each v.sets as set, j}
                {@const extraSet = j >= planned(ex)}
                {@const gap = timing.m[`${v.key}|${j}`]}
                <div class="set" class:active={activeSet(v) === j} class:logged={filled(set)} class:hit={filled(set) && v.target && Number(set.reps) >= v.target} data-set={j} style:--n={j}>
                  <span class="set-n">{extraSet ? '+' : ''}{j + 1}<i class="set-gap" class:slow={gap !== undefined && gap > restLen(s) + SLACK && firstSet !== `${v.key}|${j}`}>{gap === undefined ? '' : `+${mmss(Math.round(gap))}`}</i></span>
                  <label class="set-in"><input type="number" inputmode="decimal" step="0.5" min="0" value={set.kg ?? ''} placeholder={hint(v, j)}
                    onfocus={() => (pick[v.key] = j)} oninput={(e) => kg(v, j, e)} aria-label="Set {j + 1} weight" /><span>kg</span></label>
                  <label class="set-in reps"><input type="number" inputmode="numeric" min="0" value={set.reps ?? ''} placeholder={v.target ?? ''}
                    onfocus={() => (pick[v.key] = j)} oninput={(e) => reps(v, j, e)} onchange={(e) => { if (e.currentTarget.value !== '') startRest(restFor(v), restAfter(v)); }}
                    aria-label="Set {j + 1} {v.unit}" /><span>/ {v.target ?? '?'}{v.unit === 's' ? ' s' : ''}</span></label>
                  {#if extraSet}
                    <button class="set-x" onclick={() => { deleteSet(s, ui.date, v.key, j); save(); }} aria-label="Remove set {j + 1}">✕</button>
                  {:else}<span></span>{/if}
                </div>
            {#if open && activeSet(v) === j}
              {@const aj = j}
              {@const cur = v.sets[aj] || {}}
              {@const near = Number(hint(v, aj)) || 0}
              {@const rb = repButtons(v.target, v.unit)}
              {@const sb = v.unit === 's' ? secButtons(v.target) : []}
              <div class="qp">
                <div class="qp-head">Quick pick · <b>Set {aj + 1}</b>{#if cur.kg}<span> · {fmtKg(cur.kg)}</span>{/if}</div>
                <div class="qp-cols" class:solo={!rb.length && !sb.length}>
                  <div class="qp-kg">
                    <div class="qp-label">Weight</div>
                    <div class="qp-list" use:centre={`${aj}|${cur.kg}|${near}`} role="group" aria-label="Weight for set {aj + 1}">
                      {#each kgs as w (w)}
                        <button class="qp-w" class:sel={cur.kg !== undefined && cur.kg !== '' && Number(cur.kg) === w}
                          class:near={(cur.kg === undefined || cur.kg === '') && near === w}
                          onclick={() => pickKg(v, aj, w)}>{w} <span>kg</span></button>
                      {/each}
                    </div>
                    <div class="qp-custom">
                      <input type="number" inputmode="decimal" step="0.25" min="0" placeholder="Custom kg" bind:value={customKg}
                        onkeydown={(e) => { if (e.key === 'Enter') addKg(v, aj); }} aria-label="Custom weight" />
                      <button onclick={() => addKg(v, aj)} aria-label="Add custom weight">+</button>
                    </div>
                  </div>
                  {#if rb.length}
                    <div class="qp-reps">
                      <div class="qp-label">Reps</div>
                      <div class="qp-grid" role="group" aria-label="Reps for set {aj + 1}">
                        {#each rb as r}
                          <button class="qp-r" class:sel={filled(cur) && Number(cur.reps) === r} class:goal={r === v.target}
                            onclick={() => pickReps(v, aj, r)}>{r}</button>
                        {/each}
                      </div>
                      <div class="qp-note muted small">Tapping reps logs the set and starts rest.</div>
                    </div>
                  {:else if sb.length}
                    <div class="qp-reps">
                      <div class="qp-label">Timed set</div>
                      <button class="btn primary qp-timer-btn" onclick={() => runTimedSet(v, aj, ex.name)}>Start {v.target || 30}s timer</button>
                      <div class="qp-grid secs" role="group" aria-label="Seconds for set {aj + 1}">
                        {#each sb as sec}
                          <button class="qp-r" class:sel={filled(cur) && Number(cur.reps) === sec} class:goal={sec === v.target}
                            onclick={() => pickReps(v, aj, sec)}>{sec}s</button>
                        {/each}
                      </div>
                      <div class="qp-note muted small">Run the circular dial, or tap seconds to log directly.</div>
                    </div>
                  {/if}
                </div>
              </div>
            {/if}
              {/each}
            </div>
            <button class="btn add-set" onclick={() => addSet(v)}>+ Add a set</button>
            {#if ex.extra}<button class="btn danger del-ex" onclick={() => delEx(v.key)}>Remove this exercise</button>{/if}
          </div></div>
        </div>
      {:else}
        <div class="empty-state">Nothing here yet. Add your first exercise below.</div>
      {/each}
    </div>

    {#if b && s.cardio.machines.length}
      <div class="c-label">Cardio</div>
      <div class="extras" style="grid-template-columns:1fr;margin:0"><CardioCard dIso={ui.date} onopen={() => openCardioFrom(b.id)} /></div>
    {/if}

    <div class="add-ex">
      <div class="c-label">Add an exercise for today</div>
      <div class="add-ex-row">
        <input class="field" id="new-ex" list="ex-names" placeholder="Name, like Dips" autocomplete="off" aria-label="Exercise name" bind:value={nName}
          onkeydown={(e) => { if (e.key === 'Enter') addEx(); }} />
        <input class="field" id="new-sets" type="number" inputmode="numeric" min="1" bind:value={nSets} aria-label="Sets" />
        <input class="field" id="new-reps" bind:value={nReps} aria-label="Target reps" />
        <button class="btn" onclick={addEx}>Add</button>
      </div>
      <div class="muted small">Sets, then target reps. Only added to this day.</div>
      <datalist id="ex-names">{#each known as n}<option value={n}></option>{/each}</datalist>
    </div>

    <RestBar />

    {#if b}
      <button class="btn primary finish" disabled={isDone} onclick={finish}>{isDone ? 'Gym marked done' : 'Mark gym done'}</button>
    {:else}
      <button class="btn primary finish" onclick={() => closeGym()}>Done</button>
    {/if}

    {#if sheet.pack}
      <div class="pack">
        <div class="pack-card" role="dialog" aria-modal="true" aria-label="Before you leave">
          <div class="sheet-title" style="font-size:24px">Don't forget your things</div>
          <div class="muted small">Tick each one as you pack it.</div>
          <div class="pack-items">
            {#each items as t, i}
              <label class="pack-item" style:--i={i}><input type="checkbox" bind:checked={packed[i]} /><span>{t}</span></label>
            {/each}
          </div>
          <div class="c-actions">
            <button class="btn" onclick={() => (sheet.pack = false)}>Back</button>
            <button class="btn primary" disabled={leftToPack > 0} onclick={finish}>{leftToPack ? `${leftToPack} still to pack` : 'All packed, mark gym done'}</button>
          </div>
        </div>
      </div>
    {/if}
  </div>
{/if}
