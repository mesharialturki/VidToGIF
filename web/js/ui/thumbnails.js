/** Builds the trim bar's film strip and the filter previews in the background. */
import { state } from "../core/state.js";
import { $, h } from "../core/utils.js";
import { workPlayer } from "../media/player.js";
import { timeline } from "../media/timeline.js";
import { renderFilterPreviews } from "./panels/filters.js";

const STRIP_FRAMES = 8;
let generation = 0;
let running = Promise.resolve();

/** Stops any thumbnail work and resolves once the work player is free. */
export function stopThumbnails() {
  generation++;
  return running;
}

function drawCover(canvas, video) {
  const ctx = canvas.getContext("2d");
  const targetAspect = canvas.width / canvas.height;
  let sw = video.videoWidth;
  let sh = sw / targetAspect;
  if (sh > video.videoHeight) {
    sh = video.videoHeight;
    sw = sh * targetAspect;
  }
  try {
    ctx.drawImage(video, (video.videoWidth - sw) / 2, (video.videoHeight - sh) / 2, sw, sh, 0, 0, canvas.width, canvas.height);
  } catch { /* frame not available */ }
}

async function build(myGeneration) {
  const isCurrent = () => myGeneration === generation && !state.busy;
  const canvases = Array.from({ length: STRIP_FRAMES }, () => h("canvas", { width: 80, height: 96 }));
  $("trim-strip").replaceChildren(...canvases);

  for (let i = 0; i < STRIP_FRAMES; i++) {
    if (!isCurrent()) return;
    await workPlayer.seek((timeline.duration * (i + 0.5)) / STRIP_FRAMES);
    if (!isCurrent()) return;
    drawCover(canvases[i], workPlayer.video);
    if (i === 1) renderFilterPreviews(workPlayer.video, workPlayer.clip);
  }
}

export function buildThumbnails() {
  const myGeneration = ++generation;
  running = running.then(() => build(myGeneration)).catch(() => {});
  return running;
}
