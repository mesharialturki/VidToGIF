/** Framing maths: output shape, crop area per clip, and export sizes. */
import { state } from "../core/state.js";
import { timeline } from "../media/timeline.js";

export const ASPECTS = [
  { value: "original", label: "Original" },
  { value: 1, label: "1:1" },
  { value: 4 / 5, label: "4:5" },
  { value: 9 / 16, label: "9:16" },
  { value: 16 / 9, label: "16:9" },
  { value: 3 / 4, label: "3:4" },
  { value: 4 / 3, label: "4:3" },
];

/** Width ÷ height of the finished result. "Original" follows the first clip. */
export function outputAspect() {
  if (state.aspect !== "original") return state.aspect;
  const first = timeline.clips[0];
  return first ? first.width / first.height : 1;
}

/**
 * The part of `clip` that is shown, as fractions of its frame plus pixel size.
 * Each clip is fitted to fill the output shape, so clips of different shapes
 * merge cleanly; zoom and pan then apply to all of them.
 */
export function cropRect(clip) {
  const { width: vw, height: vh } = clip;
  const aspect = outputAspect();
  let baseW = vw;
  let baseH = vw / aspect;
  if (baseH > vh) {
    baseH = vh;
    baseW = vh * aspect;
  }
  const w = baseW / state.zoom;
  const h = baseH / state.zoom;
  const centerX = vw / 2 + (state.panX * (vw - w)) / 2;
  const centerY = vh / 2 + (state.panY * (vh - h)) / 2;
  return {
    x: (centerX - w / 2) / vw,
    y: (centerY - h / 2) / vh,
    w: w / vw,
    h: h / vh,
    pixelWidth: w,
    pixelHeight: h,
  };
}

/**
 * Export size for a requested short side (0 = as large as the source allows).
 * Capped at the sharpest clip's detail, so nothing is blown up for no gain.
 * `even` rounds down to even numbers, which video encoders need.
 */
export function outputSize(shortSide, { even = false } = {}) {
  const aspect = outputAspect();
  const sourceShort = Math.max(
    ...timeline.clips.map((clip) => {
      const crop = cropRect(clip);
      return Math.min(crop.pixelWidth, crop.pixelHeight);
    }),
  );
  const short = Math.floor(shortSide ? Math.min(shortSide, sourceShort) : sourceShort);
  let width = aspect >= 1 ? Math.round(short * aspect) : short;
  let height = aspect >= 1 ? short : Math.round(short / aspect);
  if (even) {
    width -= width % 2;
    height -= height % 2;
  }
  return { width: Math.max(2, width), height: Math.max(2, height) };
}
