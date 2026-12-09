/** Draws captions and image overlays on top of the video frame. */
import { state } from "../core/state.js";
import { clamp } from "../core/utils.js";

export const TEXT_STYLES = [
  { id: "caption", label: "Caption bar" },
  { id: "bold", label: "Bold outline" },
  { id: "neon", label: "Neon" },
  { id: "label", label: "Label" },
];

export const TEXT_COLORS = ["#ffffff", "#111111", "#ffd60a", "#ff3d7f", "#3ddcff", "#7cff6b", "#b26bff", "#ff8a3d"];

const FONT = "Outfit, system-ui, -apple-system, sans-serif";

function wrapLines(ctx, text, maxWidth, maxLines = 5) {
  const lines = [];
  let line = "";
  for (const word of text.split(/\s+/)) {
    const candidate = line ? `${line} ${word}` : word;
    if (ctx.measureText(candidate).width > maxWidth && line) {
      lines.push(line);
      line = word;
    } else {
      line = candidate;
    }
  }
  if (line) lines.push(line);
  return lines.slice(0, maxLines);
}

const isLightColor = (hex) => {
  const n = parseInt(hex.slice(1), 16);
  return (0.299 * (n >> 16) + 0.587 * ((n >> 8) & 255) + 0.114 * (n & 255)) / 255 > 0.6;
};

function roundedRect(ctx, x, y, w, h, r) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}

/**
 * Draws the caption. Returns its bounding box (for dragging on the preview),
 * or null when there is no text.
 */
export function drawText(ctx, width, height) {
  const { value, style, color, size, x, y } = state.text;
  const raw = value.trim();
  if (!raw) return null;

  const scale = { caption: 1, bold: 1.35, neon: 1.15, label: 1 }[style];
  const weight = { caption: 600, bold: 900, neon: 800, label: 800 }[style];
  const fontSize = Math.min(width, height) * 0.062 * size * scale;

  ctx.save();
  ctx.font = `${weight} ${fontSize}px ${FONT}`;
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";

  const text = style === "bold" ? raw.toUpperCase() : raw;
  const lines = wrapLines(ctx, text, width * (style === "caption" ? 0.9 : 0.84));
  const lineHeight = fontSize * 1.22;
  const blockHeight = lines.length * lineHeight;
  const padding = fontSize * 0.5;
  const centerY = clamp(height * y, blockHeight / 2 + padding, height - blockHeight / 2 - padding);
  const firstLineY = centerY - blockHeight / 2 + lineHeight / 2;
  const blockWidth = Math.max(...lines.map((l) => ctx.measureText(l).width)) + fontSize * 0.8;
  const centerX = style === "caption" ? width / 2 : clamp(width * x, blockWidth / 2, width - blockWidth / 2);
  const eachLine = (draw) => lines.forEach((line, i) => draw(line, centerX, firstLineY + i * lineHeight));

  switch (style) {
    case "caption":
      ctx.fillStyle = "rgba(0, 0, 0, 0.55)";
      ctx.fillRect(0, centerY - blockHeight / 2 - fontSize * 0.32, width, blockHeight + fontSize * 0.64);
      ctx.fillStyle = color;
      eachLine((l, lx, ly) => ctx.fillText(l, lx, ly));
      break;
    case "bold":
      ctx.lineJoin = "round";
      ctx.lineWidth = fontSize * 0.16;
      ctx.strokeStyle = "#000";
      eachLine((l, lx, ly) => ctx.strokeText(l, lx, ly));
      ctx.fillStyle = color;
      eachLine((l, lx, ly) => ctx.fillText(l, lx, ly));
      break;
    case "neon":
      ctx.shadowColor = color;
      ctx.fillStyle = color;
      ctx.shadowBlur = fontSize * 0.6;
      eachLine((l, lx, ly) => ctx.fillText(l, lx, ly));
      eachLine((l, lx, ly) => ctx.fillText(l, lx, ly));
      ctx.shadowBlur = fontSize * 0.12;
      ctx.fillStyle = "#fff";
      eachLine((l, lx, ly) => ctx.fillText(l, lx, ly));
      break;
    case "label":
      ctx.fillStyle = color;
      eachLine((l, lx, ly) => {
        const w = ctx.measureText(l).width + fontSize * 0.7;
        const h = lineHeight * 0.98;
        roundedRect(ctx, lx - w / 2, ly - h / 2, w, h, fontSize * 0.28);
        ctx.fill();
      });
      ctx.fillStyle = isLightColor(color) ? "#111" : "#fff";
      eachLine((l, lx, ly) => ctx.fillText(l, lx, ly));
      break;
  }
  ctx.restore();

  return style === "caption"
    ? { x0: 0, x1: width, y0: centerY - blockHeight / 2 - fontSize * 0.6, y1: centerY + blockHeight / 2 + fontSize * 0.6 }
    : {
        x0: centerX - blockWidth / 2, x1: centerX + blockWidth / 2,
        y0: centerY - blockHeight / 2 - fontSize * 0.4, y1: centerY + blockHeight / 2 + fontSize * 0.4,
      };
}

/** Size of a sticker in output pixels. */
export function stickerBox(sticker, width) {
  const w = sticker.size * width;
  return { w, h: (w * sticker.image.height) / sticker.image.width };
}

/** Draws image overlays; `highlight` outlines one of them (preview only). */
export function drawStickers(ctx, width, height, highlight = -1) {
  state.stickers.forEach((sticker, index) => {
    const { w, h } = stickerBox(sticker, width);
    ctx.save();
    ctx.translate(sticker.x * width, sticker.y * height);
    ctx.rotate((sticker.rotation * Math.PI) / 180);
    ctx.drawImage(sticker.image, -w / 2, -h / 2, w, h);
    if (index === highlight) {
      const line = Math.max(2, width / 180);
      ctx.lineWidth = line;
      ctx.setLineDash([line * 4, line * 3]);
      ctx.strokeStyle = "#38bdf8";
      ctx.strokeRect(-w / 2 - line, -h / 2 - line, w + line * 2, h + line * 2);
    }
    ctx.restore();
  });
}
