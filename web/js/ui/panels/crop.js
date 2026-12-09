/** Crop panel: output shape, zoom, mirror. (Pan and pinch-zoom happen on the preview.) */
import { emit, on } from "../../core/events.js";
import { state } from "../../core/state.js";
import { $, h, markSelected } from "../../core/utils.js";
import { ASPECTS } from "../../render/geometry.js";

const zoomRange = $("zoom-range");
let aspectChips = [];

function sync() {
  markSelected(aspectChips, (chip) => chip.aspect === state.aspect);
  zoomRange.value = Math.round(state.zoom * 100);
  $("zoom-value").textContent = `${state.zoom.toFixed(1)}×`;
  $("btn-mirror").classList.toggle("is-on", state.mirror);
}

export function initCropPanel() {
  aspectChips = ASPECTS.map(({ value, label }) => {
    const chip = h("button", {
      className: "chip",
      onclick: () => {
        state.aspect = value;
        state.panX = state.panY = 0;
        sync();
        emit("crop-changed");
      },
    }, label);
    chip.aspect = value;
    return chip;
  });
  $("aspect-chips").append(...aspectChips);

  zoomRange.addEventListener("input", () => {
    state.zoom = zoomRange.value / 100;
    sync();
  });
  $("btn-mirror").addEventListener("click", () => {
    state.mirror = !state.mirror;
    sync();
  });
  $("btn-reset-crop").addEventListener("click", () => {
    state.zoom = 1;
    state.panX = state.panY = 0;
    sync();
  });

  on("zoom-changed", sync);
  on("edits-reset", sync);
  sync();
}
