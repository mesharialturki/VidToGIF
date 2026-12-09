/**
 * Animated GIF encoder.
 *
 * Each frame gets its own 256-colour palette (median-cut), with optional
 * Floyd–Steinberg dithering for smooth gradients, then LZW compression.
 * Pure JavaScript with no DOM access, so it also runs in Node for tests.
 */

const MAX_CODES = 4096;

// LZW dictionary shared between calls; `generation` invalidates it cheaply.
const dictCode = new Int16Array(MAX_CODES << 8);
const dictGeneration = new Int32Array(MAX_CODES << 8);
let generation = 0;

/** Growable byte buffer. */
class ByteWriter {
  constructor(initialSize = 1024) {
    this.bytes = new Uint8Array(Math.max(1024, initialSize | 0));
    this.length = 0;
  }

  reserve(count) {
    if (this.length + count <= this.bytes.length) return;
    const grown = new Uint8Array(Math.max(this.bytes.length * 2, this.length + count));
    grown.set(this.bytes.subarray(0, this.length));
    this.bytes = grown;
  }

  byte(value) {
    if (this.length >= this.bytes.length) this.reserve(1);
    this.bytes[this.length++] = value;
  }

  uint16(value) {
    this.byte(value & 255);
    this.byte((value >> 8) & 255);
  }

  ascii(text) {
    for (const ch of text) this.byte(ch.charCodeAt(0));
  }

  write(array) {
    this.reserve(array.length);
    this.bytes.set(array, this.length);
    this.length += array.length;
  }

  result() {
    return this.bytes.slice(0, this.length);
  }
}

/* -------------------------------------------------------------------------
   Colour quantisation (median cut on a 15-bit colour histogram)
   ------------------------------------------------------------------------- */

const colorKey = (r, g, b) => ((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3);

// Green differences are most visible to the eye, blue the least.
const WEIGHT_R = 1.0;
const WEIGHT_G = 1.25;
const WEIGHT_B = 0.8;
const DITHER_STRENGTH = 0.72; // below 1 to limit shimmer between frames

/**
 * Reduces an RGBA image to at most 256 colours.
 * @returns {{ palette: Uint8Array, indices: Uint8Array }} palette is 768 bytes (RGB × 256)
 */
export function quantize(rgba, width, height, dither) {
  const pixelCount = width * height;
  const count = new Uint32Array(32768);
  const sumR = new Uint32Array(32768);
  const sumG = new Uint32Array(32768);
  const sumB = new Uint32Array(32768);

  for (let i = 0, j = 0; i < pixelCount; i++, j += 4) {
    const r = rgba[j], g = rgba[j + 1], b = rgba[j + 2];
    const key = colorKey(r, g, b);
    count[key]++;
    sumR[key] += r;
    sumG[key] += g;
    sumB[key] += b;
  }

  const colors = [];
  for (let key = 0; key < 32768; key++) if (count[key]) colors.push(key);
  const keys = Int32Array.from(colors);

  const makeBox = (lo, hi) => {
    let rMin = 31, rMax = 0, gMin = 31, gMax = 0, bMin = 31, bMax = 0, pixels = 0;
    for (let i = lo; i < hi; i++) {
      const key = keys[i], r = key >> 10, g = (key >> 5) & 31, b = key & 31;
      if (r < rMin) rMin = r; if (r > rMax) rMax = r;
      if (g < gMin) gMin = g; if (g > gMax) gMax = g;
      if (b < bMin) bMin = b; if (b > bMax) bMax = b;
      pixels += count[key];
    }
    const spans = [(rMax - rMin) * WEIGHT_R, (gMax - gMin) * WEIGHT_G, (bMax - bMin) * WEIGHT_B];
    const axis = spans.indexOf(Math.max(...spans));
    return { lo, hi, pixels, axis, score: hi - lo < 2 ? -1 : pixels * spans[axis] };
  };

  let boxes;
  if (keys.length <= 256) {
    boxes = Array.from(keys, (_, i) => ({ lo: i, hi: i + 1 }));
  } else {
    boxes = [makeBox(0, keys.length)];
    while (boxes.length < 256) {
      let best = -1;
      for (let i = 0; i < boxes.length; i++) if (boxes[i].score > 0 && (best < 0 || boxes[i].score > boxes[best].score)) best = i;
      if (best < 0) break;
      const box = boxes[best];
      const shift = [10, 5, 0][box.axis];
      keys.subarray(box.lo, box.hi).sort((a, b) => ((a >> shift) & 31) - ((b >> shift) & 31));
      let seen = 0;
      let split = box.lo + 1;
      for (let i = box.lo; i < box.hi; i++) {
        seen += count[keys[i]];
        if (seen >= box.pixels / 2) { split = i + 1; break; }
      }
      split = Math.min(Math.max(split, box.lo + 1), box.hi - 1);
      boxes[best] = makeBox(box.lo, split);
      boxes.push(makeBox(split, box.hi));
    }
  }

  // Palette = average colour of each box
  const palette = new Uint8Array(768);
  const boxOfKey = new Int16Array(32768);
  boxes.forEach((box, index) => {
    let n = 0, r = 0, g = 0, b = 0;
    for (let i = box.lo; i < box.hi; i++) {
      const key = keys[i];
      n += count[key]; r += sumR[key]; g += sumG[key]; b += sumB[key];
      boxOfKey[key] = index;
    }
    if (n) {
      palette[index * 3] = Math.round(r / n);
      palette[index * 3 + 1] = Math.round(g / n);
      palette[index * 3 + 2] = Math.round(b / n);
    }
  });

  const indices = new Uint8Array(pixelCount);
  if (!dither) {
    for (let i = 0, j = 0; i < pixelCount; i++, j += 4) indices[i] = boxOfKey[colorKey(rgba[j], rgba[j + 1], rgba[j + 2])];
    return { palette, indices };
  }

  // Floyd–Steinberg dithering with a nearest-colour cache
  const paletteSize = boxes.length;
  const nearestCache = new Int16Array(32768).fill(-1);
  const nearest = (r, g, b) => {
    let bestIndex = 0, bestDistance = Infinity;
    for (let p = 0; p < paletteSize; p++) {
      const dr = r - palette[p * 3], dg = g - palette[p * 3 + 1], db = b - palette[p * 3 + 2];
      const distance = dr * dr * 2 + dg * dg * 4 + db * db * 3;
      if (distance < bestDistance) { bestDistance = distance; bestIndex = p; }
    }
    return bestIndex;
  };
  const clampByte = (v) => (v < 0 ? 0 : v > 255 ? 255 : v);
  let errorRow = new Float32Array((width + 2) * 3);
  let nextErrorRow = new Float32Array((width + 2) * 3);

  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const i = y * width + x, j = i * 4, e = (x + 1) * 3;
      const r = clampByte(rgba[j] + errorRow[e]);
      const g = clampByte(rgba[j + 1] + errorRow[e + 1]);
      const b = clampByte(rgba[j + 2] + errorRow[e + 2]);
      const key = colorKey(r | 0, g | 0, b | 0);
      let p = nearestCache[key];
      if (p < 0) nearestCache[key] = p = nearest(r, g, b);
      indices[i] = p;

      const er = (r - palette[p * 3]) * DITHER_STRENGTH;
      const eg = (g - palette[p * 3 + 1]) * DITHER_STRENGTH;
      const eb = (b - palette[p * 3 + 2]) * DITHER_STRENGTH;
      errorRow[e + 3] += er * 7 / 16; errorRow[e + 4] += eg * 7 / 16; errorRow[e + 5] += eb * 7 / 16;
      nextErrorRow[e - 3] += er * 3 / 16; nextErrorRow[e - 2] += eg * 3 / 16; nextErrorRow[e - 1] += eb * 3 / 16;
      nextErrorRow[e] += er * 5 / 16; nextErrorRow[e + 1] += eg * 5 / 16; nextErrorRow[e + 2] += eb * 5 / 16;
      nextErrorRow[e + 3] += er / 16; nextErrorRow[e + 4] += eg / 16; nextErrorRow[e + 5] += eb / 16;
    }
    [errorRow, nextErrorRow] = [nextErrorRow, errorRow];
    nextErrorRow.fill(0);
  }
  return { palette, indices };
}

/* -------------------------------------------------------------------------
   LZW compression (GIF variant, 8-bit minimum code size)
   ------------------------------------------------------------------------- */

function writeLzw(indices, out) {
  const MIN_CODE_SIZE = 8;
  const CLEAR = 256;
  const END = 257;
  let codeSize = 9;
  let nextCode = 258;
  generation++;

  const packed = new ByteWriter((indices.length >> 1) + 1024);
  let bits = 0;
  let bitCount = 0;
  const emit = (code) => {
    bits |= code << bitCount;
    bitCount += codeSize;
    while (bitCount >= 8) {
      packed.byte(bits & 255);
      bits >>>= 8;
      bitCount -= 8;
    }
  };

  emit(CLEAR);
  let prefix = indices[0];
  for (let i = 1; i < indices.length; i++) {
    const symbol = indices[i];
    const key = (prefix << 8) | symbol;
    if (dictGeneration[key] === generation) {
      prefix = dictCode[key];
      continue;
    }
    emit(prefix);
    if (nextCode === MAX_CODES) {
      emit(CLEAR);
      nextCode = 258;
      codeSize = 9;
      generation++;
    } else {
      if (nextCode >= 1 << codeSize) codeSize++;
      dictCode[key] = nextCode++;
      dictGeneration[key] = generation;
    }
    prefix = symbol;
  }
  emit(prefix);
  emit(END);
  if (bitCount > 0) packed.byte(bits & 255);

  // Image data is stored in sub-blocks of at most 255 bytes.
  out.byte(MIN_CODE_SIZE);
  for (let offset = 0; offset < packed.length; offset += 255) {
    const size = Math.min(255, packed.length - offset);
    out.byte(size);
    out.write(packed.bytes.subarray(offset, offset + size));
  }
  out.byte(0);
}

/* -------------------------------------------------------------------------
   GIF file structure
   ------------------------------------------------------------------------- */

/** Encodes one RGBA frame (image descriptor + local palette + pixels). */
export function encodeFrame(rgba, width, height, { dither = true } = {}) {
  const { palette, indices } = quantize(rgba, width, height, dither);
  const out = new ByteWriter(((width * height) >> 1) + 2048);
  out.byte(0x2c); // image descriptor
  out.uint16(0);
  out.uint16(0);
  out.uint16(width);
  out.uint16(height);
  out.byte(0x87); // local colour table, 256 entries
  out.write(palette);
  writeLzw(indices, out);
  return out.result();
}

function header(width, height) {
  const out = new ByteWriter(64);
  out.ascii("GIF89a");
  out.uint16(width);
  out.uint16(height);
  out.byte(0x70); // no global colour table
  out.byte(0);
  out.byte(0);
  // Loop forever (NETSCAPE2.0 application extension)
  out.byte(0x21); out.byte(0xff); out.byte(11);
  out.ascii("NETSCAPE2.0");
  out.byte(3); out.byte(1); out.uint16(0); out.byte(0);
  return out.result();
}

const frameDelay = (centiseconds) =>
  new Uint8Array([0x21, 0xf9, 4, 0x04, centiseconds & 255, (centiseconds >> 8) & 255, 0, 0]);

/**
 * Splits frame timing into whole centiseconds without drift
 * (e.g. 30 fps → 3, 3, 4, 3, 3, 4 …).
 */
export function frameDelays(frameCount, fps) {
  return Array.from({ length: frameCount }, (_, i) => Math.round(((i + 1) * 100) / fps) - Math.round((i * 100) / fps));
}

/**
 * Assembles the file. Frames can repeat in `order` (used for boomerang) without
 * being encoded twice. Returns the parts, ready for `new Blob(parts)`.
 */
export function assembleGif(width, height, frames, order, delays) {
  const parts = [header(width, height)];
  order.forEach((frameIndex, i) => parts.push(frameDelay(delays[i]), frames[frameIndex]));
  parts.push(new Uint8Array([0x3b]));
  return parts;
}
