/** Images panel: add photos / stickers on top of the video and adjust the selected one. */
import { on } from "../../core/events.js";
import { state } from "../../core/state.js";
import { $, h, toast } from "../../core/utils.js";

const MAX_IMAGE_SIDE = 1400; // keeps memory use reasonable on phones

const selected = () => state.stickers[state.selectedSticker] ?? null;

function syncControls() {
  const sticker = selected();
  $("image-controls").hidden = !sticker;
  $("image-tip").hidden = !!sticker;
  if (!sticker) return;
  $("image-size").value = Math.round(sticker.size * 100);
  $("image-rotate").value = Math.round(sticker.rotation);
  $("image-rotate-value").textContent = `${Math.round(sticker.rotation)}°`;
}

function render() {
  const list = $("image-list");
  for (const chip of list.querySelectorAll(".image-chip")) chip.remove();
  state.stickers.forEach((sticker, index) => {
    list.append(h("button", {
      className: `chip image-chip${index === state.selectedSticker ? " is-on" : ""}`,
      onclick: () => { state.selectedSticker = index; render(); },
    }, h("img", { src: sticker.thumb, alt: "" }), `Image ${index + 1}`));
  });
  syncControls();
}

/** Draws `source` scaled to fit within `maxSide`. */
function scaledCanvas(source, maxSide) {
  const scale = Math.min(1, maxSide / Math.max(source.width, source.height));
  const canvas = h("canvas", {
    width: Math.max(1, Math.round(source.width * scale)),
    height: Math.max(1, Math.round(source.height * scale)),
  });
  canvas.getContext("2d").drawImage(source, 0, 0, canvas.width, canvas.height);
  return canvas;
}

async function addImage(file) {
  if (!file) return;
  const url = URL.createObjectURL(file);
  const img = new Image();
  img.src = url;
  try {
    await img.decode();
  } catch {
    toast("Sorry, that image couldn't be opened.");
    return;
  } finally {
    // decode() has finished reading the file either way
    setTimeout(() => URL.revokeObjectURL(url), 0);
  }
  const image = scaledCanvas(img, MAX_IMAGE_SIDE);
  const thumb = scaledCanvas(image, 64).toDataURL("image/png");
  state.stickers.push({ image, thumb, x: 0.5, y: 0.42, size: 0.35, rotation: 0 });
  state.selectedSticker = state.stickers.length - 1;
  render();
  toast("Image added — drag it to move, pinch to resize.");
}

export function initImagesPanel() {
  $("image-file").addEventListener("change", (e) => {
    addImage(e.target.files[0]);
    e.target.value = "";
  });
  $("image-size").addEventListener("input", (e) => {
    const sticker = selected();
    if (sticker) sticker.size = e.target.value / 100;
  });
  $("image-rotate").addEventListener("input", (e) => {
    const sticker = selected();
    if (!sticker) return;
    sticker.rotation = Number(e.target.value);
    $("image-rotate-value").textContent = `${sticker.rotation}°`;
  });
  $("image-front").addEventListener("click", () => {
    const [sticker] = state.stickers.splice(state.selectedSticker, 1);
    if (!sticker) return;
    state.stickers.push(sticker);
    state.selectedSticker = state.stickers.length - 1;
    render();
  });
  $("image-delete").addEventListener("click", () => {
    if (state.selectedSticker < 0) return;
    state.stickers.splice(state.selectedSticker, 1);
    state.selectedSticker = state.stickers.length - 1;
    render();
  });

  on("sticker-selected", render);
  on("edits-reset", render);
  render();
}
