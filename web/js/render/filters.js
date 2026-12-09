/**
 * Colour looks. Each preset is a set of parameters; the user's Adjust sliders
 * are layered on top. The result becomes one 3×3 colour matrix + offset that
 * the GPU applies to every pixel.
 */

export const PRESETS = [
  { id: "normal", name: "Normal", params: {} },
  { id: "vivid", name: "Vivid", params: { sat: 1.35, contrast: 1.1 } },
  { id: "pop", name: "Pop", params: { sat: 1.7, contrast: 1.12, bright: 0.02 } },
  { id: "warm", name: "Warm", params: { warmth: 0.5, sat: 1.1 } },
  { id: "golden", name: "Golden", params: { warmth: 0.8, bright: 0.04, contrast: 1.05, vignette: 0.3, sat: 1.1 } },
  { id: "cool", name: "Cool", params: { warmth: -0.6, sat: 1.05 } },
  { id: "dreamy", name: "Dreamy", params: { bright: 0.06, contrast: 0.85, sat: 1.15, fade: 0.25, tint: 0.6 } },
  { id: "fade", name: "Fade", params: { fade: 0.55, sat: 0.8 } },
  { id: "vintage", name: "Vintage", params: { sepia: 0.35, fade: 0.4, contrast: 0.95, vignette: 0.45, grain: 0.25, warmth: 0.2 } },
  { id: "film", name: "Film", params: { grain: 0.35, fade: 0.25, warmth: 0.25, contrast: 1.06 } },
  { id: "sepia", name: "Sepia", params: { sepia: 1, contrast: 1.05 } },
  { id: "bw", name: "B&W", params: { sat: 0, contrast: 1.15 } },
  { id: "noir", name: "Noir", params: { sat: 0, contrast: 1.5, bright: -0.04, vignette: 0.55, grain: 0.15 } },
  { id: "drama", name: "Drama", params: { contrast: 1.35, sat: 1.2, bright: -0.03, vignette: 0.5 } },
];

/** Adjust sliders. `min: 0` sliders only add an effect. */
export const ADJUSTMENTS = [
  { key: "bright", name: "Brightness", min: -100 },
  { key: "contrast", name: "Contrast", min: -100 },
  { key: "sat", name: "Saturation", min: -100 },
  { key: "warmth", name: "Warmth", min: -100 },
  { key: "fade", name: "Fade", min: -100 },
  { key: "vignette", name: "Vignette", min: 0 },
  { key: "grain", name: "Grain", min: 0 },
];

const clamp01 = (v) => Math.min(1, Math.max(0, v));

/** Combines a preset with the Adjust slider values (each -100 … 100). */
export function resolveLook(presetId, adjust) {
  const p = (PRESETS.find((x) => x.id === presetId) ?? PRESETS[0]).params;
  return {
    bright: (p.bright ?? 0) + (adjust.bright / 100) * 0.25,
    contrast: (p.contrast ?? 1) * (1 + (adjust.contrast / 100) * 0.6),
    sat: Math.max(0, (p.sat ?? 1) * (1 + adjust.sat / 100)),
    warmth: (p.warmth ?? 0) + adjust.warmth / 100,
    fade: clamp01((p.fade ?? 0) + adjust.fade / 100),
    vignette: clamp01((p.vignette ?? 0) + adjust.vignette / 100),
    grain: clamp01((p.grain ?? 0) + adjust.grain / 100),
    sepia: p.sepia ?? 0,
    tint: p.tint ?? 0,
  };
}

const IDENTITY = [1, 0, 0, 0, 1, 0, 0, 0, 1];
const SEPIA = [0.393, 0.769, 0.189, 0.349, 0.686, 0.168, 0.272, 0.534, 0.131];

/** Multiplies two row-major 3×3 matrices. */
function multiply(a, b) {
  const out = new Array(9);
  for (let row = 0; row < 3; row++) {
    for (let col = 0; col < 3; col++) {
      out[row * 3 + col] = a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col] + a[row * 3 + 2] * b[6 + col];
    }
  }
  return out;
}

/** Turns look parameters into what the shader needs. */
export function buildColorTransform(look) {
  // Saturation around Rec.709 luminance
  const s = look.sat;
  const [lr, lg, lb] = [0.2126, 0.7152, 0.0722];
  let m = [
    lr * (1 - s) + s, lg * (1 - s), lb * (1 - s),
    lr * (1 - s), lg * (1 - s) + s, lb * (1 - s),
    lr * (1 - s), lg * (1 - s), lb * (1 - s) + s,
  ];
  if (look.sepia > 0) {
    const mix = SEPIA.map((v, i) => v * look.sepia + IDENTITY[i] * (1 - look.sepia));
    m = multiply(mix, m);
  }

  // Warmth (orange ↔ blue) and tint (pink) as colour offsets
  let offset = [
    look.warmth * 0.09 + look.tint * 0.04,
    look.warmth * 0.015 - look.tint * 0.04,
    -look.warmth * 0.09 + look.tint * 0.04,
  ];

  // Contrast pivots around mid-grey; brightness lifts everything
  const c = look.contrast;
  m = m.map((v) => v * c);
  offset = offset.map((v) => v * c + 0.5 * (1 - c) + look.bright);

  // Fade lifts the blacks and softens the whites
  const k = look.fade * 0.3;
  m = m.map((v) => v * (1 - k));
  offset = offset.map((v) => v * (1 - k) + k * 0.45);

  return {
    matrix: new Float32Array([m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]]), // column-major for WebGL
    offset: new Float32Array(offset),
    vignette: look.vignette,
    grain: look.grain,
  };
}

let cachedKey = "";
let cachedTransform = null;

/** The colour transform for the current state (recomputed only when it changes). */
export function currentColorTransform(state) {
  const key = state.filter + JSON.stringify(state.adjust);
  if (key !== cachedKey) {
    cachedKey = key;
    cachedTransform = buildColorTransform(resolveLook(state.filter, state.adjust));
  }
  return cachedTransform;
}
