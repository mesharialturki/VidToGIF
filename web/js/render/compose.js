/** Puts one finished frame together: video → look → images → text. */
import { state } from "../core/state.js";
import { currentColorTransform } from "./filters.js";
import { cropRect } from "./geometry.js";
import { drawStickers, drawText } from "./overlays.js";

/**
 * Draws a complete frame into `ctx`.
 * @returns the caption's bounding box (or null), for hit-testing on the preview
 */
export function composeFrame(renderer, video, clip, ctx, width, height, { seed = 0, highlightSticker = -1 } = {}) {
  const crop = cropRect(clip);
  if (renderer.ok && renderer.render(video, crop, currentColorTransform(state), { mirror: state.mirror, seed })) {
    ctx.drawImage(renderer.canvas, 0, 0, width, height);
  } else {
    // Fallback without WebGL: framing still works, filters don't.
    ctx.save();
    if (state.mirror) {
      ctx.translate(width, 0);
      ctx.scale(-1, 1);
    }
    ctx.drawImage(video, crop.x * clip.width, crop.y * clip.height, crop.pixelWidth, crop.pixelHeight, 0, 0, width, height);
    ctx.restore();
  }
  drawStickers(ctx, width, height, highlightSticker);
  return drawText(ctx, width, height);
}
