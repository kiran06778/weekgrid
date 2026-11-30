<script>
  import { untrack } from 'svelte';
  import Header from './components/Header.svelte';
  import Toast from './components/Toast.svelte';
  import Intro from './components/Intro.svelte';
  import Scene from './components/Scene.svelte';
  import Sheet from './components/Sheet.svelte';
  import TimerRing from './components/TimerRing.svelte';
  import Today from './views/Today.svelte';
  import Week from './views/Week.svelte';
  import Timetable from './views/Timetable.svelte';
  import Settings from './views/Settings.svelte';
  import { ui, store, rollover } from './lib/store.svelte.js';
  import { dial, activeDialKind, openDial, cardio, cardioElapsed } from './lib/gymui.svelte.js';
  import { machineOf, mmss } from './lib/gym.js';
  import { refreshScene } from './lib/scene.js';
  import { installTilt, installGyro } from './lib/tilt.js';
  import { reduced } from './lib/motion.js';

  let intro = $state(!reduced());

  // New day while the app stays open: move "today" along.
  function tick() { if (!ui.busy && rollover()) { ui.enter++; refreshScene(); } }
  let main;
  $effect(() => installTilt());
  $effect(() => installGyro(main));
  $effect(() => { ui.view; untrack(() => refreshScene()); });
  $effect(() => {
    const t = setInterval(tick, 60000);
    return () => clearInterval(t);
  });
</script>

<svelte:document onvisibilitychange={() => { if (!document.hidden) tick(); }} />

<Scene />
<Header />

<main bind:this={main}>
  {#key ui.enter}
    <section class="view active {ui.slide}" class:enter={ui.enter > 0 && !reduced()} id="view-{ui.view}">
      {#if ui.view === 'today'}<Today />
      {:else if ui.view === 'week'}<Week />
      {:else if ui.view === 'timetable'}<Timetable />
      {:else}<Settings />{/if}
    </section>
  {/key}
</main>

<div id="fx" aria-hidden="true"></div>
<Sheet />
{#if !ui.gym && !dial.open && activeDialKind() === 'cardio' && cardio.s}
  {@const m = machineOf(store.data, cardio.s.machine)}
  {@const el = cardioElapsed()}
  {@const shown = m?.mode === 'down' ? Math.ceil(Math.max(0, cardio.s.goal - el)) : Math.floor(el)}
  <button class="float-dial-pill" onclick={() => openDial('cardio')}>
    <span>{m?.name || 'Cardio'}</span>
    <b>{mmss(shown)}</b>
    <em>Dial ↗</em>
  </button>
{/if}
<TimerRing />
<Toast />
{#if intro}<Intro ondone={() => (intro = false)} />{/if}
