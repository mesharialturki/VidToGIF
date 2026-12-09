/**
 * Getting the finished file onto the device. Three environments:
 *   1. Android app  → native bridge saves into the Gallery (and can share).
 *   2. Claude page  → the page's "downloads" capability.
 *   3. Any browser  → a normal download link.
 */

const bridge = window.AndroidBridge ?? null;

/** True inside the GIF Studio Android app. */
export const isAndroidApp = !!bridge;

const downloadsCapability = (() => {
  try {
    return window.claude?.use ? Promise.resolve(window.claude.use("downloads")).catch(() => null) : Promise.resolve(null);
  } catch {
    return Promise.resolve(null);
  }
})();

/** Streams the file to the Android app in chunks (big strings would exhaust memory). */
async function saveViaAndroid(blob, filename) {
  if (!bridge.begin(filename, blob.type || "")) return false;
  const CHUNK = 3 * 1024 * 1024; // a multiple of 3 keeps each base64 piece independent
  for (let offset = 0; offset < blob.size; offset += CHUNK) {
    const bytes = new Uint8Array(await blob.slice(offset, offset + CHUNK).arrayBuffer());
    let binary = "";
    for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
    if (!bridge.chunk(btoa(binary))) return false;
  }
  return bridge.end();
}

function downloadLink(url, filename) {
  const link = Object.assign(document.createElement("a"), { href: url, download: filename });
  document.body.append(link);
  link.click();
  link.remove();
}

/**
 * Saves `blob`. Resolves to { message, canShare }.
 * `url` is an object URL for the same blob (used by the plain-download fallback).
 */
export async function saveFile(blob, url, filename) {
  if (bridge) {
    const ok = await saveViaAndroid(blob, filename).catch(() => false);
    return ok
      ? { message: "Saved to your Gallery ✓", canShare: true }
      : { message: "Sorry, the file couldn't be saved.", canShare: false };
  }

  const downloads = await downloadsCapability;
  if (downloads) {
    try {
      await downloads.save({ filename, data: blob });
      return { message: "Saved ✓", canShare: false };
    } catch (error) {
      const messages = {
        declined: "Save cancelled.",
        rate_limited: "One moment — then tap Save again.",
        too_large: "This file is too large to save here. Try a lower resolution.",
      };
      if (messages[error?.code]) return { message: messages[error.code], canShare: false };
      // Otherwise fall through to a plain download.
    }
  }

  downloadLink(url, filename);
  const what = filename.endsWith(".gif") ? "GIF" : "video";
  return { message: `If nothing downloaded, press and hold the ${what} above to save it.`, canShare: false };
}

/** Opens the Android share sheet for the last saved file. */
export function shareLastSaved() {
  bridge?.shareLast();
}

/** Lets the Android back button close open sheets first. `handler` returns true if it handled it. */
export function onBackButton(handler) {
  window.__onBack = handler;
}
