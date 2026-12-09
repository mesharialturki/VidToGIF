/** All editing choices live here; rendering reads from it every frame. */

export const NEUTRAL_ADJUSTMENTS = Object.freeze({
  bright: 0, contrast: 0, sat: 0, warmth: 0, fade: 0, vignette: 0, grain: 0,
});

/** Everything the user can change while editing (reset when starting a new project). */
const defaultEdits = () => ({
  // Framing
  aspect: "original", // or a width ÷ height ratio such as 1 or 9/16
  zoom: 1,
  panX: 0, // -1 … 1
  panY: 0,
  mirror: false,

  // Look
  filter: "normal",
  adjust: { ...NEUTRAL_ADJUSTMENTS },
  adjustKey: "bright",

  // Overlays
  text: { value: "", style: "caption", color: "#ffffff", x: 0.5, y: 0.78, size: 1 },
  stickers: [], // { image, thumb, x, y, size, rotation }
  selectedSticker: -1,

  // Playback
  speed: 1,
  boomerang: false,
});

export const state = {
  // App status
  ready: false, // a video is open
  busy: false, // loading or exporting
  paused: false,
  scrubbing: false, // a trim handle is being dragged
  tab: "filters",

  // Timeline (seconds across all merged clips)
  trimStart: 0,
  trimEnd: 0,
  selectedClip: 0,

  ...defaultEdits(),
};

export function resetEdits() {
  Object.assign(state, defaultEdits());
}

/** Length of the finished result in seconds. */
export function outputDuration() {
  const length = (state.trimEnd - state.trimStart) / state.speed;
  return state.boomerang ? length * 2 : length;
}
