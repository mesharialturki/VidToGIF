/** Clips panel: the merged videos in order — select, reorder, remove, add more. */
import { emit } from "../../core/events.js";
import { state } from "../../core/state.js";
import { $, formatTime, h } from "../../core/utils.js";
import { moveClip, removeClip, timeline } from "../../media/timeline.js";
import { seekPreview } from "../preview.js";

function clipCard(clip, index) {
  const thumb = h("span", { className: "clip-thumb" }, h("span", { className: "clip-number" }, String(index + 1)));
  if (clip.thumb) thumb.style.backgroundImage = `url("${clip.thumb}")`;
  return h("button", {
    className: `clip-card${index === state.selectedClip ? " is-on" : ""}`,
    ariaLabel: `Clip ${index + 1}, ${formatTime(clip.duration)}`,
    onclick: () => {
      state.selectedClip = index;
      renderClips();
      if (clip.start >= state.trimStart && clip.start < state.trimEnd) seekPreview(clip.start);
    },
  }, thumb, formatTime(clip.duration));
}

function addCard() {
  const input = h("input", { type: "file", accept: "video/*", multiple: true, ariaLabel: "Add clips" });
  input.addEventListener("change", () => {
    emit("files-picked", [...input.files], { append: true });
    input.value = "";
  });
  return h("label", { className: "clip-card is-add file-trigger" },
    h("span", { className: "clip-thumb" }, h("span", { style: "font-size:28px;font-weight:300" }, "+")),
    "Add", input);
}

export function renderClips() {
  const count = timeline.clips.length;
  $("clip-list").replaceChildren(...timeline.clips.map(clipCard), addCard());
  $("clip-earlier").disabled = state.selectedClip <= 0;
  $("clip-later").disabled = state.selectedClip >= count - 1;
  $("clip-remove").disabled = count <= 1;
}

function move(offset) {
  state.selectedClip = moveClip(state.selectedClip, offset);
  emit("timeline-changed", { resetTrim: false });
}

export function initClipsPanel() {
  $("clip-earlier").addEventListener("click", () => move(-1));
  $("clip-later").addEventListener("click", () => move(1));
  $("clip-remove").addEventListener("click", () => {
    if (timeline.clips.length <= 1) return;
    removeClip(state.selectedClip);
    emit("timeline-changed", { resetTrim: true });
  });
}
