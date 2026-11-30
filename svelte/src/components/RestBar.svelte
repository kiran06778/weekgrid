<script>
  import { store } from '../lib/store.svelte.js';
  import { REST_CHOICES, restLen, mmss } from '../lib/gym.js';
  import {
    live, dial, warm, warmRunning, hold, holdLeft,
    rest, restRunning, startRest, stopRest, moreRest, setRestLen, openDial, activeDialKind
  } from '../lib/gymui.svelte.js';

  const rOn = $derived(restRunning());
  const wOn = $derived(warmRunning());
  const hOn = $derived(hold.active);
  const on = $derived(rOn || wOn || hOn);
  const left = $derived(
    hOn ? holdLeft() : wOn ? Math.max(0, (warm.end - live.now) / 1000) : rOn ? Math.max(0, (rest.end - live.now) / 1000) : 0
  );
  const total = $derived(hOn ? hold.total : wOn ? warm.total : rest.total);
  const len = $derived(restLen(store.data));
  const label = $derived(
    hOn ? `Set · ${hold.name}` : wOn ? 'Warmup' : rOn && rest.label ? `Rest · ${rest.label}` : 'Rest'
  );
  const canOpen = $derived(Boolean(activeDialKind()) && !dial.open);
</script>

<div class="rest" class:on class:rang={rest.rang || warm.rang} id="rest">
  <div class="rest-top">
    {#if canOpen}
      <button class="rest-pill-open" onclick={() => openDial()} aria-label="Open full-screen timer">
        <span class="rest-label">{label}</span>
        <span class="rest-expand">Full screen ↗</span>
      </button>
    {:else}
      <span class="rest-label">{label}</span>
    {/if}
    <span id="rest-time">{on ? mmss(Math.ceil(left)) : rest.rang || warm.rang ? 'Go' : mmss(len)}</span>
  </div>
  <div class="rest-track"><div id="rest-fill" style:width="{on && total ? (left / total) * 100 : 0}%"></div></div>
  <div class="rest-row">
    {#each REST_CHOICES as sec}
      <button class="chip-btn" class:sel={len === sec} onclick={() => setRestLen(sec)}>{mmss(sec)}</button>
    {/each}
    <button class="chip-btn" onclick={moreRest}>+15 s</button>
    {#if canOpen}
      <button class="chip-btn" onclick={() => openDial()}>Dial</button>
    {/if}
    <button class="chip-btn go" onclick={() => (restRunning() ? stopRest() : startRest())}>{rOn ? 'Skip' : 'Start rest'}</button>
  </div>
</div>
