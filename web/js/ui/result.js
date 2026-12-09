/** The "your GIF is ready" sheet: preview, save and (in the Android app) share. */
import { $, formatBytes, h, timestampedName } from "../core/utils.js";
import { saveFile, shareLastSaved } from "../platform/save.js";

let current = null; // { blob, url, filename }

export function showResult({ blob, extension, width, height, frameCount }) {
  if (current) URL.revokeObjectURL(current.url);
  const url = URL.createObjectURL(blob);
  current = { blob, url, filename: timestampedName(extension) };

  const media = extension === "gif"
    ? h("img", { src: url, alt: "Your GIF" })
    : h("video", { src: url, controls: true, loop: true, playsInline: true, autoplay: true, muted: true });
  $("result-media").replaceChildren(media);

  const kind = extension === "gif" ? "GIF" : `Video (${extension.toUpperCase()})`;
  const frames = frameCount ? ` · ${frameCount} frames` : "";
  $("result-info").textContent = `${kind} · ${width}×${height}${frames} · ${formatBytes(blob.size)}`;
  $("result-message").textContent = "";
  $("btn-result-share").hidden = true;
  $("result").hidden = false;
}

export const isResultOpen = () => !$("result").hidden;

export function closeResult() {
  $("result").hidden = true;
  $("result-media").replaceChildren(); // stops the preview video
}

async function save() {
  if (!current) return;
  $("result-message").textContent = "Saving…";
  const { message, canShare } = await saveFile(current.blob, current.url, current.filename);
  $("result-message").textContent = message;
  $("btn-result-share").hidden = !canShare;
}

export function initResult() {
  $("btn-result-save").addEventListener("click", save);
  $("btn-result-share").addEventListener("click", shareLastSaved);
  $("btn-result-back").addEventListener("click", closeResult);
}
