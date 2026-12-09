/**
 * Renders the edited timeline to a finished file:
 *   - GIF: steps through the timeline frame by frame (exact, any speed, boomerang).
 *   - Video: plays the timeline in real time and records it (keeps the sound).
 */
import { state } from "../core/state.js";
import { clamp, formatTime, yieldToBrowser } from "../core/utils.js";
import { workPlayer } from "../media/player.js";
import { timeline } from "../media/timeline.js";
import { composeFrame } from "../render/compose.js";
import { outputSize } from "../render/geometry.js";
import { Renderer } from "../render/renderer.js";
import { assembleGif, encodeFrame, frameDelays } from "./gif-encoder.js";

const MAX_GIF_FRAMES = 1500;
const renderer = new Renderer();

/** Thrown when the user taps Cancel. */
export class ExportCancelled extends Error {}

/* ---------- Video format support ---------- */

const RECORDER_TYPES = [
  "video/mp4;codecs=avc1.640028,mp4a.40.2",
  "video/mp4;codecs=avc1.42E01E,mp4a.40.2",
  "video/mp4;codecs=avc1",
  "video/mp4",
  "video/webm;codecs=vp9,opus",
  "video/webm;codecs=vp8,opus",
  "video/webm",
];

export const videoFormat = (() => {
  try {
    if (!window.MediaRecorder || !HTMLCanvasElement.prototype.captureStream) return null;
    const mime = RECORDER_TYPES.find((type) => MediaRecorder.isTypeSupported(type));
    return mime ? { mime, extension: mime.includes("mp4") ? "mp4" : "webm" } : null;
  } catch {
    return null;
  }
})();

/* ---------- Shared helpers ---------- */

function createOutputCanvas(width, height) {
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  return canvas;
}

const grainSeed = (frameNumber) => (frameNumber * 7.31) % 97;

/* ---------- GIF ---------- */

/** Timeline times of every GIF frame for the current trim, speed and fps. */
export function gifFrameTimes(fps) {
  const step = state.speed / fps;
  const times = [];
  for (let t = state.trimStart; t < state.trimEnd - 1e-6 && times.length < MAX_GIF_FRAMES; t += step) times.push(t);
  return times.length ? times : [state.trimStart];
}

/** Number of frames in the final GIF (boomerang adds the way back). */
export function gifFrameCount(fps) {
  const n = gifFrameTimes(fps).length;
  return state.boomerang && n > 2 ? n * 2 - 2 : n;
}

/**
 * @param options { shortSide, fps, dither }
 * @param hooks   { onProgress(fraction, text), isCancelled() }
 */
export async function renderGif({ shortSide, fps, dither }, { onProgress, isCancelled }) {
  await document.fonts?.ready;
  const { width, height } = outputSize(shortSide);
  const canvas = createOutputCanvas(width, height);
  const ctx = canvas.getContext("2d", { willReadFrequently: true });
  renderer.resize(width, height);
  workPlayer.setMuted(true);
  workPlayer.pause();

  const times = gifFrameTimes(fps);
  const frames = [];
  for (let i = 0; i < times.length; i++) {
    if (isCancelled()) throw new ExportCancelled();
    await workPlayer.seek(times[i]);
    composeFrame(renderer, workPlayer.video, workPlayer.clip, ctx, width, height, { seed: grainSeed(i) });
    frames.push(encodeFrame(ctx.getImageData(0, 0, width, height).data, width, height, { dither }));
    onProgress((i + 1) / times.length, `Frame ${i + 1} of ${times.length}`);
    await yieldToBrowser();
  }

  const order = frames.map((_, i) => i);
  if (state.boomerang && frames.length > 2) {
    for (let i = frames.length - 2; i >= 1; i--) order.push(i);
  }
  const blob = new Blob(assembleGif(width, height, frames, order, frameDelays(order.length, fps)), { type: "image/gif" });
  return { blob, width, height, extension: "gif", frameCount: order.length };
}

/* ---------- Video ---------- */

let audioContext = null;
const audioSources = new Map(); // <video> → MediaElementAudioSourceNode (can only be created once)

/**
 * Must run directly inside the tap handler: phones only allow sound to start
 * from a user gesture. Returns an audio destination, or null without sound.
 */
export function prepareAudio(withSound) {
  if (!withSound) return null;
  try {
    audioContext ??= new (window.AudioContext || window.webkitAudioContext)();
    audioContext.resume();
    const destination = audioContext.createMediaStreamDestination();
    for (const video of workPlayer.elements) {
      if (!audioSources.has(video)) audioSources.set(video, audioContext.createMediaElementSource(video));
      const source = audioSources.get(video);
      source.disconnect();
      source.connect(destination);
    }
    return destination;
  } catch {
    return null;
  }
}

/**
 * @param options { shortSide, audio } where audio comes from prepareAudio()
 * @param hooks   { onProgress, isCancelled, onNotice(message) }
 */
export async function renderVideo({ shortSide, audio }, { onProgress, isCancelled, onNotice }) {
  await document.fonts?.ready;
  const { width, height } = outputSize(shortSide, { even: true });
  const canvas = createOutputCanvas(width, height);
  const ctx = canvas.getContext("2d");
  renderer.resize(width, height);

  workPlayer.pause();
  workPlayer.setMuted(!audio);
  workPlayer.setRate(state.speed);
  await workPlayer.seek(state.trimStart);
  composeFrame(renderer, workPlayer.video, workPlayer.clip, ctx, width, height);

  const stream = canvas.captureStream(30);
  const audioTrack = audio?.stream.getAudioTracks()[0];
  if (audioTrack) stream.addTrack(audioTrack);

  const recorder = new MediaRecorder(stream, {
    mimeType: videoFormat.mime,
    videoBitsPerSecond: Math.round(clamp(width * height * 30 * 0.26, 4e6, 40e6)),
    audioBitsPerSecond: 192000,
  });
  const chunks = [];
  recorder.ondataavailable = (event) => event.data?.size && chunks.push(event.data);
  const stopped = new Promise((resolve) => { recorder.onstop = resolve; });

  recorder.start(250);
  try {
    await workPlayer.video.play();
  } catch {
    workPlayer.setMuted(true);
    await workPlayer.play();
    onNotice?.("Sound couldn't be included on this device.");
  }

  const total = state.trimEnd - state.trimStart;
  let frameNumber = 0;
  let switching = false;
  await new Promise((resolve) => {
    const step = () => {
      if (isCancelled()) return resolve();
      const time = workPlayer.time;
      if (time >= state.trimEnd) return resolve();
      if (!switching && workPlayer.atClipEnd) {
        switching = true;
        workPlayer.advance().then((more) => {
          switching = false;
          if (!more) resolve();
        });
      }
      if (!switching && workPlayer.video.readyState >= 2) {
        composeFrame(renderer, workPlayer.video, workPlayer.clip, ctx, width, height, { seed: grainSeed(frameNumber++) });
      }
      onProgress((time - state.trimStart) / total, `Recording ${formatTime(time - state.trimStart)} / ${formatTime(total)}`);
      requestAnimationFrame(step);
    };
    step();
  });

  workPlayer.pause();
  workPlayer.setMuted(true);
  workPlayer.setRate(1);
  if (recorder.state !== "inactive") recorder.stop();
  await stopped;
  if (isCancelled()) throw new ExportCancelled();

  const blob = new Blob(chunks, { type: videoFormat.mime.split(";")[0] });
  return { blob, width, height, extension: videoFormat.extension };
}
