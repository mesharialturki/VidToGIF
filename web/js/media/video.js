/** Helpers for loading, probing and seeking <video> elements. */
import { clamp, delay, waitForEvent } from "../core/utils.js";

let nextClipId = 1;

export function createVideoElement(parent) {
  const video = document.createElement("video");
  video.muted = true;
  video.playsInline = true;
  video.preload = "auto";
  video.setAttribute("playsinline", "");
  video.setAttribute("webkit-playsinline", "");
  parent?.append(video);
  return video;
}

/** Resolves once the video has a frame to draw (or gives up after a timeout). */
export function waitUntilReady(video, timeoutMs = 8000) {
  if (video.readyState >= 2) return Promise.resolve();
  return Promise.race([
    waitForEvent(video, "loadeddata"),
    waitForEvent(video, "error"),
    delay(timeoutMs),
  ]);
}

/** Seeks and resolves when the new frame is available. */
export function seekTo(video, time, timeoutMs = 4000) {
  const target = clamp(time, 0, Math.max(0, (video.duration || 0) - 0.001));
  if (Math.abs(video.currentTime - target) < 0.0005 && video.readyState >= 2) return Promise.resolve();
  const seeked = waitForEvent(video, "seeked", timeoutMs);
  video.currentTime = target;
  return seeked;
}

/** Some recorded files report an infinite duration until you seek to the end. */
async function resolveDuration(video) {
  if (Number.isFinite(video.duration) && video.duration > 0) return video.duration;
  const changed = waitForEvent(video, "durationchange", 3000);
  video.currentTime = 1e9;
  await changed;
  video.currentTime = 0;
  return Number.isFinite(video.duration) ? video.duration : 0;
}

/** A small square picture of the clip for the clip list (null if the browser can't provide one). */
async function captureThumbnail(video, time) {
  try {
    await seekTo(video, time, 2500);
    if (video.readyState < 2) return null;
    const size = 128;
    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = size;
    const side = Math.min(video.videoWidth, video.videoHeight);
    canvas.getContext("2d").drawImage(
      video,
      (video.videoWidth - side) / 2, (video.videoHeight - side) / 2, side, side,
      0, 0, size, size,
    );
    return canvas.toDataURL("image/jpeg", 0.7);
  } catch {
    return null;
  }
}

/**
 * Reads a video file's size, length and a thumbnail.
 * Returns a clip description, or null if this device can't play the file.
 */
export async function probeVideoFile(file) {
  const url = URL.createObjectURL(file);
  const video = createVideoElement(document.getElementById("media-pool"));
  try {
    video.src = url;
    const loaded = await Promise.race([
      waitForEvent(video, "loadedmetadata").then(() => true),
      waitForEvent(video, "error").then(() => false),
      delay(15000).then(() => false),
    ]);
    if (!loaded || !video.videoWidth) throw new Error("unsupported");
    const duration = await resolveDuration(video);
    if (!duration) throw new Error("no duration");
    const thumb = await captureThumbnail(video, Math.min(0.3, duration / 2));
    return {
      id: nextClipId++,
      name: file.name || "",
      lastModified: file.lastModified || 0,
      url,
      duration,
      width: video.videoWidth,
      height: video.videoHeight,
      thumb,
      start: 0,
    };
  } catch {
    URL.revokeObjectURL(url);
    return null;
  } finally {
    video.removeAttribute("src");
    video.load();
    video.remove();
  }
}
