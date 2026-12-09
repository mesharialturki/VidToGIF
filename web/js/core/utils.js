/** Small, dependency-free helpers shared across the app. */

export const $ = (id) => document.getElementById(id);

export const clamp = (value, min, max) => (value < min ? min : value > max ? max : value);

export const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Lets the browser paint (e.g. a progress bar) between heavy steps. */
export const yieldToBrowser = () => new Promise((resolve) => setTimeout(resolve, 0));

/** 75.3 → "1:15.3" */
export function formatTime(seconds) {
  const tenths = Math.max(0, Math.round(seconds * 10));
  const minutes = Math.floor(tenths / 600);
  const rest = (tenths % 600) / 10;
  return `${minutes}:${rest < 10 ? "0" : ""}${rest.toFixed(1)}`;
}

export function formatBytes(bytes) {
  if (bytes >= 1048576) return `${(bytes / 1048576).toFixed(1)} MB`;
  return `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

/** "gif-studio-20261209-192500.gif" */
export function timestampedName(extension) {
  const d = new Date();
  const p = (n) => String(n).padStart(2, "0");
  const date = `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}`;
  const time = `${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`;
  return `gif-studio-${date}-${time}.${extension}`;
}

/** Resolves when `eventName` fires on `target`, or after `timeoutMs` (if given). */
export function waitForEvent(target, eventName, timeoutMs) {
  return new Promise((resolve) => {
    let timer = 0;
    const done = () => {
      clearTimeout(timer);
      target.removeEventListener(eventName, done);
      resolve();
    };
    target.addEventListener(eventName, done);
    if (timeoutMs) timer = setTimeout(done, timeoutMs);
  });
}

/** Creates an element: h("button", { className: "chip", onclick }, "Label") */
export function h(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter((c) => c !== null && c !== undefined));
  return node;
}

/** Toggles `is-on` on every element in `items`, only on the one where `isOn` is true. */
export function markSelected(items, isOn) {
  for (const item of items) item.classList.toggle("is-on", isOn(item));
}

let toastTimer = 0;
export function toast(message, durationMs = 2600) {
  const node = $("toast");
  node.textContent = message;
  node.classList.add("is-visible");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => node.classList.remove("is-visible"), durationMs);
}

/** A light tap feeling on phones that support it (Android). */
export function haptic() {
  try { navigator.vibrate?.(8); } catch { /* not supported */ }
}
