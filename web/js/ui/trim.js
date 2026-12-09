/** The trim bar: film strip, clip boundaries, two drag handles and the playhead. */
import { outputDuration, state } from "../core/state.js";
import { $, clamp, formatTime, h } from "../core/utils.js";
import { previewPlayer } from "../media/player.js";
import { timeline } from "../media/timeline.js";
import { isSeeking, onPreviewFrame, seekPreview } from "./preview.js";

const MIN_LENGTH = 0.3;
const bar = $("trim");
let dragging = null; // "start" | "end"

const percent = (time) => `${(time / (timeline.duration || 1)) * 100}%`;

export function renderTrim() {
  const { trimStart, trimEnd } = state;
  const selection = $("trim-selection");
  selection.style.left = percent(trimStart);
  selection.style.width = percent(trimEnd - trimStart);
  $("trim-shade-left").style.width = percent(trimStart);
  $("trim-shade-right").style.width = percent(timeline.duration - trimEnd);
  $("trim-start").textContent = formatTime(trimStart);
  $("trim-end").textContent = formatTime(trimEnd);
  const changed = state.speed !== 1 || state.boomerang;
  $("trim-length").textContent = `${outputDuration().toFixed(1)}s${changed ? " output" : ""}`;

  // White lines where one clip ends and the next begins
  $("trim-cuts").replaceChildren(
    ...timeline.clips.slice(1).map((clip) => h("div", { className: "trim-cut", style: `left:${percent(clip.start)}` })),
  );
}

function setPlayhead(time) {
  $("trim-playhead").style.left = percent(time);
}

const timeAt = (event) => {
  const r = bar.getBoundingClientRect();
  return clamp((event.clientX - r.left) / r.width, 0, 1) * timeline.duration;
};

function onDown(event) {
  const time = timeAt(event);
  dragging = Math.abs(time - state.trimStart) <= Math.abs(time - state.trimEnd) ? "start" : "end";
  bar.setPointerCapture(event.pointerId);
  state.scrubbing = true;
  previewPlayer.pause();
  onMove(event);
}

function onMove(event) {
  if (!dragging) return;
  const time = timeAt(event);
  const minLength = Math.min(MIN_LENGTH, timeline.duration);
  if (dragging === "start") state.trimStart = clamp(time, 0, state.trimEnd - minLength);
  else state.trimEnd = clamp(time, state.trimStart + minLength, timeline.duration);
  renderTrim();
  // Show the frame under the handle (skipped while the previous seek is still running)
  if (!isSeeking()) seekPreview(dragging === "start" ? state.trimStart : state.trimEnd, false);
}

function onUp() {
  if (!dragging) return;
  dragging = null;
  state.scrubbing = false;
  seekPreview(state.trimStart);
}

export function initTrim() {
  bar.addEventListener("pointerdown", onDown);
  bar.addEventListener("pointermove", onMove);
  bar.addEventListener("pointerup", onUp);
  bar.addEventListener("pointercancel", onUp);
  onPreviewFrame(setPlayhead);
}
