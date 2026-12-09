/** Speed panel: playback speed and boomerang. */
import { emit, on } from "../../core/events.js";
import { state } from "../../core/state.js";
import { $, h, markSelected } from "../../core/utils.js";

const SPEEDS = [0.25, 0.5, 1, 1.5, 2, 3];
let chips = [];

function sync() {
  markSelected(chips, (chip) => chip.speed === state.speed);
  const toggle = $("boomerang-switch");
  toggle.classList.toggle("is-on", state.boomerang);
  toggle.setAttribute("aria-checked", String(state.boomerang));
}

function update(changes) {
  Object.assign(state, changes);
  sync();
  emit("playback-changed");
}

export function initSpeedPanel() {
  chips = SPEEDS.map((speed) => {
    const chip = h("button", { className: "chip", onclick: () => update({ speed }) }, `${speed}×`);
    chip.speed = speed;
    return chip;
  });
  $("speed-chips").append(...chips);
  $("boomerang-switch").addEventListener("click", () => update({ boomerang: !state.boomerang }));
  on("edits-reset", sync);
  sync();
}
