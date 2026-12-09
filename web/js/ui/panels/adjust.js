/** Adjust panel: pick a setting (chip), then fine-tune it with one slider. */
import { on } from "../../core/events.js";
import { state } from "../../core/state.js";
import { $, h } from "../../core/utils.js";
import { ADJUSTMENTS } from "../../render/filters.js";

const range = $("adjust-range");
const chips = [];

const signed = (value, min) => (value > 0 && min < 0 ? `+${value}` : `${value}`);

function sync() {
  const current = ADJUSTMENTS.find((a) => a.key === state.adjustKey);
  const value = state.adjust[current.key];
  range.min = current.min;
  range.max = 100;
  range.value = value;
  $("adjust-value").textContent = signed(value, current.min);
  ADJUSTMENTS.forEach((adjustment, i) => {
    const chip = chips[i];
    const v = state.adjust[adjustment.key];
    chip.classList.toggle("is-on", adjustment.key === state.adjustKey);
    chip.querySelector("small").textContent = v ? signed(v, adjustment.min) : "";
  });
}

export function initAdjustPanel() {
  for (const adjustment of ADJUSTMENTS) {
    const chip = h("button", { className: "chip", onclick: () => { state.adjustKey = adjustment.key; sync(); } }, `${adjustment.name} `, h("small"));
    chips.push(chip);
  }
  $("adjust-chips").append(...chips);

  range.addEventListener("input", () => {
    state.adjust[state.adjustKey] = Number(range.value);
    sync();
  });
  range.addEventListener("dblclick", () => {
    state.adjust[state.adjustKey] = 0;
    sync();
  });
  $("adjust-reset").addEventListener("click", () => {
    for (const key of Object.keys(state.adjust)) state.adjust[key] = 0;
    sync();
  });
  on("edits-reset", sync);
  sync();
}
