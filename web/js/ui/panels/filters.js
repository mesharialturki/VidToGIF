/** Filters panel: a row of live previews of every colour look. */
import { on } from "../../core/events.js";
import { NEUTRAL_ADJUSTMENTS, state } from "../../core/state.js";
import { $, h, markSelected } from "../../core/utils.js";
import { buildColorTransform, PRESETS, resolveLook } from "../../render/filters.js";
import { Renderer } from "../../render/renderer.js";

const PREVIEW_SIZE = 136;
const previews = new Map(); // preset id → <canvas>
let cards = [];
let renderer = null;

const sync = () => markSelected(cards, (card) => card.dataset.id === state.filter);

/** Paints every filter preview from the given video frame. */
export function renderFilterPreviews(video, clip) {
  renderer ??= new Renderer();
  if (!renderer.ok || !clip) return;
  renderer.resize(PREVIEW_SIZE, PREVIEW_SIZE);
  const side = Math.min(clip.width, clip.height);
  const crop = {
    x: (clip.width - side) / 2 / clip.width,
    y: (clip.height - side) / 2 / clip.height,
    w: side / clip.width,
    h: side / clip.height,
  };
  for (const preset of PRESETS) {
    const transform = buildColorTransform(resolveLook(preset.id, NEUTRAL_ADJUSTMENTS));
    if (renderer.render(video, crop, transform, { seed: 3 })) {
      previews.get(preset.id).getContext("2d").drawImage(renderer.canvas, 0, 0);
    }
  }
}

export function initFiltersPanel() {
  cards = PRESETS.map((preset) => {
    const canvas = h("canvas", { width: PREVIEW_SIZE, height: PREVIEW_SIZE });
    previews.set(preset.id, canvas);
    const card = h("button", { className: "filter-card", onclick: () => { state.filter = preset.id; sync(); } }, canvas, preset.name);
    card.dataset.id = preset.id;
    return card;
  });
  $("filter-list").append(...cards);
  on("edits-reset", sync);
  sync();
}
