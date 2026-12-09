/** Text panel: caption, style, colour, position and size. */
import { on } from "../../core/events.js";
import { state } from "../../core/state.js";
import { $, h, markSelected } from "../../core/utils.js";
import { TEXT_COLORS, TEXT_STYLES } from "../../render/overlays.js";

let styleChips = [];
let swatches = [];

function sync() {
  const { text } = state;
  $("text-input").value = text.value;
  $("text-position").value = Math.round(text.y * 100);
  $("text-size").value = Math.round(text.size * 100);
  markSelected(styleChips, (chip) => chip.dataset.id === text.style);
  markSelected(swatches, (swatch) => swatch.dataset.color === text.color);
}

export function initTextPanel() {
  styleChips = TEXT_STYLES.map(({ id, label }) => {
    const chip = h("button", { className: "chip", onclick: () => { state.text.style = id; sync(); } }, label);
    chip.dataset.id = id;
    return chip;
  });
  $("text-styles").append(...styleChips);

  swatches = TEXT_COLORS.map((color) => {
    const swatch = h("button", { className: "swatch", style: `background:${color}`, ariaLabel: `Colour ${color}`, onclick: () => { state.text.color = color; sync(); } });
    swatch.dataset.color = color;
    return swatch;
  });
  $("text-colors").append(...swatches);

  $("text-input").addEventListener("input", (e) => { state.text.value = e.target.value; });
  $("text-position").addEventListener("input", (e) => { state.text.y = e.target.value / 100; });
  $("text-size").addEventListener("input", (e) => { state.text.size = e.target.value / 100; });

  on("text-moved", sync);
  on("edits-reset", sync);
  sync();
}
