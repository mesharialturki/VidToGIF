/**
 * The merged timeline: an ordered list of clips played back to back.
 * Every time value outside this module is "timeline time" (seconds from
 * the start of the first clip).
 */
import { clamp } from "../core/utils.js";

export const timeline = {
  /** @type {Array<{id:number,name:string,lastModified:number,url:string,duration:number,width:number,height:number,thumb:string|null,start:number}>} */
  clips: [],
  duration: 0,
};

/** Recalculates where each clip starts and the total length. */
export function recomputeTimeline() {
  let start = 0;
  for (const clip of timeline.clips) {
    clip.start = start;
    start += clip.duration;
  }
  timeline.duration = start;
}

/** Finds the clip under a timeline time and the time inside that clip. */
export function locate(time) {
  const { clips } = timeline;
  for (let index = 0; index < clips.length; index++) {
    const clip = clips[index];
    if (time < clip.start + clip.duration || index === clips.length - 1) {
      return { index, clip, local: clamp(time - clip.start, 0, Math.max(0, clip.duration - 0.001)) };
    }
  }
  return { index: -1, clip: null, local: 0 };
}

const collator = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });

/**
 * Recording order: file date first, then file name ("clip 2" before "clip 10").
 * Snapchat splits long recordings into pieces saved one after another, so this
 * puts them back in sequence.
 */
export function byRecordingOrder(a, b) {
  return a.lastModified - b.lastModified || collator.compare(a.name, b.name);
}

export function addClips(clips, { replace = false } = {}) {
  if (replace) removeAllClips();
  timeline.clips.push(...[...clips].sort(byRecordingOrder));
  recomputeTimeline();
}

export function moveClip(index, offset) {
  const target = index + offset;
  if (target < 0 || target >= timeline.clips.length) return index;
  const [clip] = timeline.clips.splice(index, 1);
  timeline.clips.splice(target, 0, clip);
  recomputeTimeline();
  return target;
}

export function removeClip(index) {
  const [clip] = timeline.clips.splice(index, 1);
  if (clip) URL.revokeObjectURL(clip.url);
  recomputeTimeline();
}

function removeAllClips() {
  for (const clip of timeline.clips) URL.revokeObjectURL(clip.url);
  timeline.clips.length = 0;
}
