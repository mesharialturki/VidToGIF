/**
 * GIF Studio — entry point.
 * Opens videos, keeps the timeline and screens in sync, and wires up every panel.
 */
import { emit, on } from "./core/events.js";
import { resetEdits, state } from "./core/state.js";
import { $, clamp, haptic, toast } from "./core/utils.js";
import { workPlayer } from "./media/player.js";
import { addClips, timeline } from "./media/timeline.js";
import { probeVideoFile } from "./media/video.js";
import { onBackButton } from "./platform/save.js";
import { cancelBusy, hideBusy, initBusy, isBusyVisible, showBusy, updateBusy } from "./ui/busy.js";
import { closeExportSheet, initExportSheet, isExportSheetOpen, openExportSheet } from "./ui/export-sheet.js";
import { initAdjustPanel } from "./ui/panels/adjust.js";
import { initClipsPanel, renderClips } from "./ui/panels/clips.js";
import { initCropPanel } from "./ui/panels/crop.js";
import { initFiltersPanel } from "./ui/panels/filters.js";
import { initImagesPanel } from "./ui/panels/images.js";
import { initSpeedPanel } from "./ui/panels/speed.js";
import { initTextPanel } from "./ui/panels/text.js";
import { initPreview, layoutPreview, restartPreview } from "./ui/preview.js";
import { closeResult, initResult, isResultOpen } from "./ui/result.js";
import { initTabs, openTab } from "./ui/tabs.js";
import { buildThumbnails, stopThumbnails } from "./ui/thumbnails.js";
import { initTrim, renderTrim } from "./ui/trim.js";

/** A single long video opens trimmed to this many seconds (GIFs get big fast). */
const SINGLE_VIDEO_DEFAULT_SECONDS = 10;

/* ---------- Opening videos ---------- */

async function openFiles(files, { append = false } = {}) {
  if (!files.length) return;
  const isNewProject = !append || !state.ready;

  showBusy(files.length > 1 ? "Loading clips…" : "Loading video…");
  const clips = [];
  for (let i = 0; i < files.length; i++) {
    updateBusy(i / files.length, files.length > 1 ? `Clip ${i + 1} of ${files.length}` : "Reading video…");
    const clip = await probeVideoFile(files[i]);
    if (clip) clips.push(clip);
  }
  hideBusy();

  const failed = files.length - clips.length;
  if (!clips.length) {
    toast("Sorry, this video format isn't supported on this device.");
    return;
  }
  if (failed) toast(`${failed} file${failed > 1 ? "s" : ""} couldn't be opened and ${failed > 1 ? "were" : "was"} skipped.`);

  await stopThumbnails();
  if (isNewProject) {
    resetEdits();
    emit("edits-reset");
  }
  addClips(clips, { replace: isNewProject });
  state.selectedClip = isNewProject ? 0 : timeline.clips.length - clips.length;
  onTimelineChanged({ resetTrim: true, isNewProject });
  if (!isNewProject) toast(`${clips.length} clip${clips.length > 1 ? "s" : ""} added — ${timeline.clips.length} in total.`);
}

/* ---------- Keeping everything in sync with the clip list ---------- */

async function onTimelineChanged({ resetTrim = false, isNewProject = false } = {}) {
  await stopThumbnails();
  const total = timeline.duration;

  if (resetTrim) {
    state.trimStart = 0;
    state.trimEnd = total;
    if (isNewProject && timeline.clips.length === 1 && total > SINGLE_VIDEO_DEFAULT_SECONDS) {
      state.trimEnd = SINGLE_VIDEO_DEFAULT_SECONDS;
      toast(`Trimmed to the first ${SINGLE_VIDEO_DEFAULT_SECONDS} s — drag the blue handles to change it.`, 3600);
    }
  } else {
    state.trimEnd = Math.min(state.trimEnd, total);
    state.trimStart = Math.min(state.trimStart, Math.max(0, state.trimEnd - 0.3));
  }
  state.selectedClip = clamp(state.selectedClip, 0, timeline.clips.length - 1);

  if (isNewProject) showEditor();
  workPlayer.reset();
  layoutPreview();
  renderTrim();
  renderClips();
  restartPreview();
  buildThumbnails();
  if (isNewProject) openTab(timeline.clips.length > 1 ? "clips" : "filters");
}

function showEditor() {
  state.ready = true;
  $("empty").hidden = true;
  $("preview-wrap").hidden = false;
  $("editor").hidden = false;
  $("btn-new").hidden = false;
  $("btn-save").hidden = false;
  $("preview-hint").style.opacity = 1;
}

/* ---------- Startup ---------- */

function bindFileInput(id, append) {
  const input = $(id);
  input.addEventListener("change", () => {
    const files = [...input.files];
    input.value = ""; // allows picking the same files again later
    openFiles(files, { append });
  });
}

function handleBack() {
  if (isBusyVisible()) { cancelBusy(); return true; }
  if (isResultOpen()) { closeResult(); return true; }
  if (isExportSheetOpen()) { closeExportSheet(); return true; }
  return false;
}

function init() {
  initTabs();
  initPreview();
  initTrim();
  initBusy();
  initResult();
  initExportSheet();
  initClipsPanel();
  initFiltersPanel();
  initAdjustPanel();
  initCropPanel();
  initTextPanel();
  initImagesPanel();
  initSpeedPanel();

  bindFileInput("open-files", false);
  bindFileInput("new-files", false);
  $("btn-save").addEventListener("click", openExportSheet);

  on("files-picked", (files, opts) => openFiles(files, opts));
  on("timeline-changed", (opts) => onTimelineChanged(opts));
  on("playback-changed", renderTrim);
  onBackButton(handleBack);

  document.addEventListener("click", (event) => {
    if (event.target.closest(".chip, .filter-card, .clip-card, .tab, .segmented button, .swatch, .switch")) haptic();
  });
}

init();
