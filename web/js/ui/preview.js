/**
 * The live preview: plays the trimmed timeline in a loop (or boomerang),
 * draws every frame with the current edits, and handles touch gestures:
 *   drag video → pan · pinch → zoom · tap → pause
 *   drag caption → move text · drag/pinch image → move/resize/rotate it
 */
import { emit, on } from "../core/events.js";
import { state } from "../core/state.js";
import { $, clamp } from "../core/utils.js";
import { previewPlayer } from "../media/player.js";
import { locate, timeline } from "../media/timeline.js";
import { composeFrame } from "../render/compose.js";
import { cropRect, outputAspect } from "../render/geometry.js";
import { stickerBox } from "../render/overlays.js";
import { Renderer } from "../render/renderer.js";
import { openTab } from "./tabs.js";

const canvas = $("preview");
const ctx = canvas.getContext("2d");
const renderer = new Renderer();

let direction = 1; // 1 = forward, -1 = boomerang on the way back
let reverseTime = 0;
let lastTimestamp = 0;
let switching = false; // a clip change or seek is in progress
let seekToken = 0;
let captionBox = null;
let frameListener = () => {};

/** `listener(time)` runs after every drawn frame (used to move the trim bar's playhead). */
export function onPreviewFrame(listener) {
  frameListener = listener;
}

/* ---------- Layout ---------- */

export function layoutPreview() {
  if (!state.ready) return;
  const stage = $("stage").getBoundingClientRect();
  const padding = 14;
  const maxW = stage.width - padding * 2;
  const maxH = stage.height - padding * 2;
  const aspect = outputAspect();
  let w = maxW;
  let h = maxW / aspect;
  if (h > maxH) {
    h = maxH;
    w = maxH * aspect;
  }
  canvas.style.width = `${Math.round(w)}px`;
  canvas.style.height = `${Math.round(h)}px`;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  canvas.width = Math.max(2, Math.round(w * dpr));
  canvas.height = Math.max(2, Math.round(h * dpr));
  renderer.resize(canvas.width, canvas.height);
}

/* ---------- Playback control ---------- */

export const isSeeking = () => switching;

/** Jumps the preview to a timeline time. The latest request wins. */
export function seekPreview(time, play = !state.paused) {
  const token = ++seekToken;
  switching = true;
  previewPlayer.seek(time).then(() => {
    if (token !== seekToken) return;
    switching = false;
    if (play) previewPlayer.play();
  });
}

/** Starts again from the trim start (after clips or trim changed). */
export function restartPreview() {
  direction = 1;
  previewPlayer.reset();
  seekPreview(state.trimStart);
}

const ICON_PLAY = '<svg width="18" height="18" viewBox="0 0 24 24" fill="#fff" aria-hidden="true"><path d="M7 4l13 8-13 8z"/></svg>';
const ICON_PAUSE = '<svg width="18" height="18" viewBox="0 0 24 24" fill="#fff" aria-hidden="true"><rect x="5" y="4" width="5" height="16" rx="1.5"/><rect x="14" y="4" width="5" height="16" rx="1.5"/></svg>';
const ICON_MUTED = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#fff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M11 5L6 9H2v6h4l5 4z" fill="#fff"/><path d="M22 9l-6 6M16 9l6 6"/></svg>';
const ICON_SOUND = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#fff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M11 5L6 9H2v6h4l5 4z" fill="#fff"/><path d="M15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14"/></svg>';

export function setPaused(paused) {
  state.paused = paused;
  $("btn-play").innerHTML = paused ? ICON_PLAY : ICON_PAUSE;
  if (paused) {
    previewPlayer.pause();
    return;
  }
  direction = 1;
  const time = previewPlayer.time;
  if (!previewPlayer.clip || time >= state.trimEnd - 0.05 || time < state.trimStart) seekPreview(state.trimStart, true);
  else previewPlayer.play();
}

export function setMuted(muted) {
  previewPlayer.setMuted(muted);
  $("btn-sound").innerHTML = muted ? ICON_MUTED : ICON_SOUND;
  if (!muted && !state.paused) previewPlayer.play();
}

/** Called every frame: loops the trimmed range, moves across clips, runs boomerang. */
function advancePlayback(dt) {
  const player = previewPlayer;
  if (!player.clip) return;

  if (direction < 0) {
    reverseTime -= dt * state.speed;
    if (reverseTime <= state.trimStart) {
      direction = 1;
      seekPreview(state.trimStart, true);
      return;
    }
    const { index, local } = locate(reverseTime);
    if (index !== player.index) {
      switching = true;
      player.useClip(index).then(() => {
        switching = false;
        player.pause();
      });
    } else if (!player.video.seeking) {
      player.video.currentTime = local;
    }
    return;
  }

  const time = player.time;
  if (time >= state.trimEnd - 0.03) {
    if (state.boomerang) {
      direction = -1;
      reverseTime = state.trimEnd;
      player.pause();
    } else {
      seekPreview(state.trimStart, true);
    }
  } else if (time < state.trimStart - 0.15) {
    seekPreview(state.trimStart, true);
  } else if (player.atClipEnd) {
    switching = true;
    player.advance().then((more) => {
      switching = false;
      if (!more) seekPreview(state.trimStart, true);
    });
  } else if (player.video.paused) {
    player.play();
  }
}

function drawFrame(timestamp) {
  const { clip, video } = previewPlayer;
  if (!clip || video.readyState < 2) return;
  captionBox = composeFrame(renderer, video, clip, ctx, canvas.width, canvas.height, {
    seed: state.paused ? 1 : (timestamp * 0.013) % 97,
    highlightSticker: state.tab === "images" ? state.selectedSticker : -1,
  });
  frameListener(previewPlayer.time);
}

function tick(timestamp) {
  requestAnimationFrame(tick);
  const dt = lastTimestamp ? Math.min(0.1, (timestamp - lastTimestamp) / 1000) : 0;
  lastTimestamp = timestamp;
  if (!state.ready || state.busy) return;
  if (!state.paused && !state.scrubbing && !switching) advancePlayback(dt);
  drawFrame(timestamp);
}

/* ---------- Gestures ---------- */

const pointers = new Map();
let gesture = "pan"; // "pan" | "sticker" | "text"
let pinchStart = null;
let moved = false;
let downTime = 0;

const toCanvas = (event) => {
  const r = canvas.getBoundingClientRect();
  return { x: ((event.clientX - r.left) / r.width) * canvas.width, y: ((event.clientY - r.top) / r.height) * canvas.height };
};

function stickerAt(point) {
  const { width, height } = canvas;
  const slack = Math.min(width, height) * 0.03;
  for (let i = state.stickers.length - 1; i >= 0; i--) {
    const sticker = state.stickers[i];
    const { w, h } = stickerBox(sticker, width);
    const angle = (-sticker.rotation * Math.PI) / 180;
    const dx = point.x - sticker.x * width;
    const dy = point.y - sticker.y * height;
    const rx = dx * Math.cos(angle) - dy * Math.sin(angle);
    const ry = dx * Math.sin(angle) + dy * Math.cos(angle);
    if (Math.abs(rx) < w / 2 + slack && Math.abs(ry) < h / 2 + slack) return i;
  }
  return -1;
}

const onCaption = (p) => captionBox && p.x >= captionBox.x0 && p.x <= captionBox.x1 && p.y >= captionBox.y0 && p.y <= captionBox.y1;

const pinchDistance = () => {
  const [a, b] = pointers.values();
  return Math.hypot(a.x - b.x, a.y - b.y) || 1;
};
const pinchAngle = () => {
  const [a, b] = pointers.values();
  return Math.atan2(b.y - a.y, b.x - a.x);
};

function panBy(dx, dy) {
  const clip = previewPlayer.clip;
  if (!clip) return;
  const crop = cropRect(clip);
  const pixelsPerPoint = crop.pixelWidth / canvas.clientWidth;
  const slackX = clip.width - crop.pixelWidth;
  const slackY = clip.height - crop.pixelHeight;
  if (slackX > 0.5) state.panX = clamp(state.panX - ((state.mirror ? -1 : 1) * dx * pixelsPerPoint * 2) / slackX, -1, 1);
  if (slackY > 0.5) state.panY = clamp(state.panY - (dy * pixelsPerPoint * 2) / slackY, -1, 1);
}

function onPointerDown(event) {
  canvas.setPointerCapture(event.pointerId);
  pointers.set(event.pointerId, { x: event.clientX, y: event.clientY, startX: event.clientX, startY: event.clientY });
  $("preview-hint").style.opacity = 0;

  if (pointers.size === 1) {
    moved = false;
    downTime = performance.now();
    const point = toCanvas(event);
    const sticker = stickerAt(point);
    if (sticker >= 0) {
      gesture = "sticker";
      state.selectedSticker = sticker;
      if (state.tab !== "images") openTab("images");
      emit("sticker-selected");
    } else if (onCaption(point)) {
      gesture = "text";
      if (state.tab !== "text") openTab("text");
    } else {
      gesture = "pan";
    }
  } else if (pointers.size === 2) {
    moved = true;
    const sticker = gesture === "sticker" ? state.stickers[state.selectedSticker] : null;
    pinchStart = { distance: pinchDistance(), angle: pinchAngle(), zoom: state.zoom, size: sticker?.size ?? 0, rotation: sticker?.rotation ?? 0 };
  }
}

function onPointerMove(event) {
  const p = pointers.get(event.pointerId);
  if (!p) return;
  const dx = event.clientX - p.x;
  const dy = event.clientY - p.y;
  p.x = event.clientX;
  p.y = event.clientY;

  if (pointers.size === 1) {
    if (Math.abs(p.x - p.startX) + Math.abs(p.y - p.startY) > 6) moved = true;
    if (!moved) return;
    if (gesture === "pan") {
      panBy(dx, dy);
    } else if (gesture === "sticker") {
      const sticker = state.stickers[state.selectedSticker];
      if (!sticker) return;
      sticker.x = clamp(sticker.x + dx / canvas.clientWidth, 0, 1);
      sticker.y = clamp(sticker.y + dy / canvas.clientHeight, 0, 1);
    } else if (gesture === "text") {
      state.text.x = clamp(state.text.x + dx / canvas.clientWidth, 0, 1);
      state.text.y = clamp(state.text.y + dy / canvas.clientHeight, 0.03, 0.97);
      emit("text-moved");
    }
  } else if (pointers.size === 2 && pinchStart) {
    const sticker = gesture === "sticker" ? state.stickers[state.selectedSticker] : null;
    if (sticker) {
      sticker.size = clamp((pinchStart.size * pinchDistance()) / pinchStart.distance, 0.03, 2);
      const degrees = pinchStart.rotation + ((pinchAngle() - pinchStart.angle) * 180) / Math.PI;
      sticker.rotation = ((degrees + 540) % 360) - 180;
      emit("sticker-selected");
    } else {
      state.zoom = clamp((pinchStart.zoom * pinchDistance()) / pinchStart.distance, 1, 5);
      emit("zoom-changed");
    }
  }
}

function onPointerUp(event) {
  if (!pointers.delete(event.pointerId)) return;
  if (pointers.size < 2) pinchStart = null;
  const isTap = pointers.size === 0 && !moved && gesture === "pan" && performance.now() - downTime < 350;
  if (isTap) setPaused(!state.paused);
}

function onWheel(event) {
  event.preventDefault();
  state.zoom = clamp(state.zoom * (event.deltaY < 0 ? 1.08 : 1 / 1.08), 1, 5);
  emit("zoom-changed");
}

/* ---------- Setup ---------- */

export function initPreview() {
  canvas.addEventListener("pointerdown", onPointerDown);
  canvas.addEventListener("pointermove", onPointerMove);
  canvas.addEventListener("pointerup", onPointerUp);
  canvas.addEventListener("pointercancel", onPointerUp);
  canvas.addEventListener("wheel", onWheel, { passive: false });
  $("btn-play").addEventListener("click", () => setPaused(!state.paused));
  $("btn-sound").addEventListener("click", () => setMuted(!previewPlayer.muted));
  window.addEventListener("resize", layoutPreview);

  on("crop-changed", layoutPreview);
  on("playback-changed", () => {
    previewPlayer.setRate(state.speed);
    direction = 1;
  });

  setPaused(false);
  setMuted(true);
  requestAnimationFrame(tick);
}
