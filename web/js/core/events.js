/**
 * A tiny publish/subscribe hub so modules can react to each other
 * without importing each other.
 *
 * Events used in the app:
 *   "timeline-changed"  clips were added, removed or reordered
 *   "crop-changed"      output shape (aspect ratio) changed
 *   "tab-changed"       (tabName)
 *   "sticker-selected"  an image overlay was tapped on the preview
 *   "playback-changed"  speed or boomerang changed
 */
const listeners = new Map();

export function on(eventName, handler) {
  if (!listeners.has(eventName)) listeners.set(eventName, []);
  listeners.get(eventName).push(handler);
}

export function emit(eventName, ...args) {
  for (const handler of listeners.get(eventName) ?? []) handler(...args);
}
