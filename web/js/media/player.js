/**
 * Plays the merged timeline using two <video> elements: while one plays,
 * the other quietly loads the next clip, so switching clips has no gap.
 * Only two elements are ever used, no matter how many clips there are.
 */
import { timeline, locate } from "./timeline.js";
import { createVideoElement, seekTo, waitUntilReady } from "./video.js";

export class TimelinePlayer {
  constructor(pool) {
    this.elements = [createVideoElement(pool), createVideoElement(pool)];
    this.activeSlot = 0;
    this.index = -1;
    this.muted = true;
    this.rate = 1;
  }

  /** The element currently showing the active clip. */
  get video() { return this.elements[this.activeSlot]; }
  get spare() { return this.elements[1 - this.activeSlot]; }
  get clip() { return timeline.clips[this.index] ?? null; }

  /** Current position in timeline time. */
  get time() { return this.clip ? this.clip.start + this.video.currentTime : 0; }

  /** True when the active clip has played to its end. */
  get atClipEnd() {
    return !!this.clip && (this.video.ended || this.video.currentTime >= this.clip.duration - 0.04);
  }

  /** Forget everything (call after clips are added, removed or reordered). */
  reset() {
    for (const video of this.elements) {
      video.pause();
      video.removeAttribute("src");
      video.load();
    }
    this.index = -1;
  }

  setMuted(muted) {
    this.muted = muted;
    this.video.muted = muted;
  }

  setRate(rate) {
    this.rate = rate;
    for (const video of this.elements) {
      try { video.playbackRate = rate; } catch { /* rate not supported */ }
    }
  }

  /** Makes clip `index` the active one and waits until it can be drawn. */
  async useClip(index) {
    const clip = timeline.clips[index];
    if (!clip) return;
    if (index === this.index && this.video.getAttribute("src") === clip.url) return;

    const previous = this.video;
    if (this.spare.getAttribute("src") === clip.url) {
      this.activeSlot = 1 - this.activeSlot; // the next clip is already loaded
    } else {
      this.video.src = clip.url;
      this.video.load();
    }
    if (previous !== this.video) previous.pause();

    this.index = index;
    this.video.muted = this.muted;
    try { this.video.playbackRate = this.rate; } catch { /* ignore */ }
    await waitUntilReady(this.video);
    this.preload(index + 1);
  }

  /** Loads clip `index` into the spare element, ready for a seamless switch. */
  preload(index) {
    const clip = timeline.clips[index];
    const spare = this.spare;
    spare.muted = true;
    if (!clip) return;
    if (spare.getAttribute("src") !== clip.url) {
      spare.src = clip.url;
      spare.load();
    } else if (spare.currentTime > 0.05) {
      spare.currentTime = 0;
    }
  }

  /** Moves to the next clip and keeps playing. Returns false at the end of the timeline. */
  async advance() {
    if (this.index + 1 >= timeline.clips.length) return false;
    await this.useClip(this.index + 1);
    if (this.video.currentTime > 0.05) await seekTo(this.video, 0);
    await this.play();
    return true;
  }

  /** Jumps to a timeline time (loading another clip if needed). */
  async seek(time) {
    const { index, local } = locate(time);
    if (index < 0) return;
    await this.useClip(index);
    await seekTo(this.video, local);
  }

  play() {
    return this.video.play().catch(() => {});
  }

  pause() {
    for (const video of this.elements) video.pause();
  }
}

const pool = document.getElementById("media-pool");

/** Drives the on-screen preview. */
export const previewPlayer = new TimelinePlayer(pool);

/** Used for thumbnails and exports, so the preview is never disturbed. */
export const workPlayer = new TimelinePlayer(pool);
