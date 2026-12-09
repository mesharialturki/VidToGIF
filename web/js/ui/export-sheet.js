/** Export options sheet and running the export. */
import { state } from "../core/state.js";
import { $, formatBytes, h, markSelected, toast } from "../core/utils.js";
import {
  ExportCancelled, gifFrameCount, prepareAudio, renderGif, renderVideo, videoFormat,
} from "../export/exporters.js";
import { outputSize } from "../render/geometry.js";
import { currentColorTransform } from "../render/filters.js";
import { hideBusy, showBusy, updateBusy } from "./busy.js";
import { showResult } from "./result.js";
import { stopThumbnails } from "./thumbnails.js";

const GIF_RESOLUTIONS = [[320, "320p"], [480, "480p"], [720, "720p"], [1080, "1080p HD"]];
const VIDEO_RESOLUTIONS = [[720, "720p"], [1080, "1080p HD"], [0, "Original"]];
const FRAME_RATES = [10, 15, 20, 25, 30];
const LARGE_GIF_BYTES = 25e6;

const options = { format: "gif", gifResolution: 480, videoResolution: 1080, fps: 15, highQuality: true, sound: true };

function estimateGifBytes(width, height, frames) {
  const bytesPerPixel = options.highQuality ? 0.55 : 0.38;
  const grainy = currentColorTransform(state).grain > 0 ? 1.5 : 1;
  return width * height * frames * bytesPerPixel * grainy;
}

function chipRow(containerId, items, isOn, onPick) {
  $(containerId).replaceChildren(...items.map(([value, label]) =>
    h("button", { className: `chip${isOn(value) ? " is-on" : ""}`, onclick: () => onPick(value) }, label)));
}

function render() {
  const isGif = options.format === "gif";
  markSelected($("format-tabs").children, (b) => b.dataset.format === options.format);
  markSelected($("quality-tabs").children, (b) => (b.dataset.quality === "high") === options.highQuality);
  $("fps-section").hidden = !isGif;
  $("quality-section").hidden = !isGif;
  $("sound-section").hidden = isGif;
  $("sound-switch").classList.toggle("is-on", options.sound);
  $("sound-switch").setAttribute("aria-checked", String(options.sound));

  if (isGif) {
    chipRow("resolution-chips", GIF_RESOLUTIONS, (v) => v === options.gifResolution, (v) => { options.gifResolution = v; render(); });
    chipRow("fps-chips", FRAME_RATES.map((f) => [f, `${f} fps`]), (v) => v === options.fps, (v) => { options.fps = v; render(); });
    const { width, height } = outputSize(options.gifResolution);
    const frames = gifFrameCount(options.fps);
    const bytes = estimateGifBytes(width, height, frames);
    $("export-info").innerHTML =
      `<b>${width} × ${height}</b> · ${frames} frames · ${(frames / options.fps).toFixed(1)} s<br>` +
      `Estimated size: <b>≈ ${formatBytes(bytes)}</b>` +
      (bytes > LARGE_GIF_BYTES ? `<br><span class="is-warning">Large file — try a lower resolution or a shorter clip for messaging apps.</span>` : "");
    $("btn-create").textContent = "Create GIF";
  } else {
    chipRow("resolution-chips", VIDEO_RESOLUTIONS, (v) => v === options.videoResolution, (v) => { options.videoResolution = v; render(); });
    const { width, height } = outputSize(options.videoResolution, { even: true });
    const seconds = (state.trimEnd - state.trimStart) / state.speed;
    $("export-info").innerHTML =
      `<b>${width} × ${height}</b> · ${seconds.toFixed(1)} s · ${videoFormat.extension.toUpperCase()}` +
      (state.boomerang ? "<br>Boomerang only applies to GIFs; the video plays forward." : "") +
      `<br>Videos record in real time, so this takes about ${Math.ceil(seconds)} s.`;
    $("btn-create").textContent = "Create video";
  }
}

export function openExportSheet() {
  if (!state.ready) return;
  render();
  $("export-sheet").hidden = false;
}

export const isExportSheetOpen = () => !$("export-sheet").hidden;
export const closeExportSheet = () => { $("export-sheet").hidden = true; };

async function runExport() {
  closeExportSheet();
  const isGif = options.format === "gif";
  // Sound has to be set up synchronously inside the tap (a phone rule).
  const audio = isGif ? null : prepareAudio(options.sound);

  let cancelled = false;
  const hooks = {
    onProgress: updateBusy,
    isCancelled: () => cancelled,
    onNotice: (message) => toast(message),
  };
  showBusy(isGif ? "Creating your GIF…" : "Creating your video…", { onCancel: () => { cancelled = true; } });

  try {
    await stopThumbnails();
    const result = isGif
      ? await renderGif({ shortSide: options.gifResolution, fps: options.fps, dither: options.highQuality }, hooks)
      : await renderVideo({ shortSide: options.videoResolution, audio }, hooks);
    hideBusy();
    showResult(result);
  } catch (error) {
    hideBusy();
    if (error instanceof ExportCancelled) return;
    console.error(error);
    toast(isGif
      ? "Something went wrong while creating the GIF. Try a lower resolution."
      : "Video export isn't working on this device. Try GIF instead.");
  }
}

export function initExportSheet() {
  const videoButton = $("format-video");
  if (videoFormat) videoButton.textContent = `Video (${videoFormat.extension.toUpperCase()})`;
  else videoButton.disabled = true;

  for (const button of $("format-tabs").children) {
    button.addEventListener("click", () => {
      if (button.disabled) return;
      options.format = button.dataset.format;
      render();
    });
  }
  for (const button of $("quality-tabs").children) {
    button.addEventListener("click", () => {
      options.highQuality = button.dataset.quality === "high";
      render();
    });
  }
  $("sound-switch").addEventListener("click", () => {
    options.sound = !options.sound;
    render();
  });
  $("btn-create").addEventListener("click", runExport);
  $("btn-export-cancel").addEventListener("click", closeExportSheet);
  $("export-sheet").addEventListener("click", (e) => { if (e.target.id === "export-sheet") closeExportSheet(); });
}
