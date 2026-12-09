/** Full-screen progress card used while loading clips and exporting. */
import { state } from "../core/state.js";
import { $ } from "../core/utils.js";
import { previewPlayer } from "../media/player.js";

let cancelHandler = null;

export function showBusy(title, { onCancel = null } = {}) {
  state.busy = true;
  previewPlayer.pause();
  cancelHandler = onCancel;
  $("busy-title").textContent = title;
  $("busy-text").textContent = "Starting…";
  $("busy-bar").style.width = "0%";
  $("btn-busy-cancel").hidden = !onCancel;
  $("busy").hidden = false;
}

export function updateBusy(fraction, text) {
  $("busy-bar").style.width = `${Math.round(Math.min(1, Math.max(0, fraction)) * 100)}%`;
  $("busy-text").textContent = text;
}

export function hideBusy() {
  state.busy = false;
  cancelHandler = null;
  $("busy").hidden = true;
  if (state.ready && !state.paused) previewPlayer.play();
}

export const isBusyVisible = () => !$("busy").hidden;

/** Same as tapping Cancel (used by the Android back button). */
export function cancelBusy() {
  cancelHandler?.();
}

export function initBusy() {
  $("btn-busy-cancel").addEventListener("click", cancelBusy);
}
