// Unit tests for the GIF encoder. Run with: npm test
import { test } from "node:test";
import assert from "node:assert/strict";
import { assembleGif, encodeFrame, frameDelays, quantize } from "../web/js/export/gif-encoder.js";

/* A minimal GIF decoder, just enough to check what the encoder writes. */
function decodeGif(bytes) {
  let pos = 0;
  const u8 = () => bytes[pos++];
  const u16 = () => bytes[pos++] | (bytes[pos++] << 8);
  const ascii = (n) => String.fromCharCode(...bytes.subarray(pos, (pos += n)));

  const signature = ascii(6);
  const width = u16();
  const height = u16();
  pos += 3;
  const frames = [];
  let loops = null;
  let delay = 0;

  for (;;) {
    const block = u8();
    if (block === 0x3b) break;
    if (block === 0x21) {
      const label = u8();
      const size = u8();
      const start = pos;
      if (label === 0xf9) delay = bytes[start + 1] | (bytes[start + 2] << 8);
      if (label === 0xff && ascii(11) === "NETSCAPE2.0") loops = bytes[pos + 2] | (bytes[pos + 3] << 8);
      pos = start + size;
      for (let n = u8(); n; n = u8()) pos += n; // sub-blocks
      continue;
    }
    assert.equal(block, 0x2c, "expected an image descriptor");
    const [, , w, h] = [u16(), u16(), u16(), u16()];
    const flags = u8();
    const palette = bytes.subarray(pos, (pos += 3 << ((flags & 7) + 1)));
    const minCodeSize = u8();
    const data = [];
    for (let n = u8(); n; n = u8()) data.push(...bytes.subarray(pos, (pos += n)));
    frames.push({ w, h, delay, palette, indices: lzwDecode(data, minCodeSize, w * h) });
  }
  return { signature, width, height, loops, frames };
}

function lzwDecode(data, minCodeSize, pixelCount) {
  const clear = 1 << minCodeSize;
  const end = clear + 1;
  let codeSize = minCodeSize + 1;
  let dict = [];
  const reset = () => {
    dict = Array.from({ length: clear + 2 }, (_, i) => (i < clear ? [i] : []));
    codeSize = minCodeSize + 1;
  };
  reset();
  const out = [];
  let bit = 0;
  let previous = null;
  const read = () => {
    let code = 0;
    for (let i = 0; i < codeSize; i++, bit++) code |= ((data[bit >> 3] >> (bit & 7)) & 1) << i;
    return code;
  };
  while (bit + codeSize <= data.length * 8) {
    const code = read();
    if (code === clear) { reset(); previous = null; continue; }
    if (code === end) break;
    let entry;
    if (code < dict.length) entry = dict[code];
    else if (previous) entry = [...previous, previous[0]];
    else throw new Error(`bad code ${code}`);
    out.push(...entry);
    if (previous) dict.push([...previous, entry[0]]);
    previous = entry;
    if (dict.length === 1 << codeSize && codeSize < 12) codeSize++;
  }
  assert.equal(out.length, pixelCount, "decoded pixel count");
  return out;
}

function solidImage(width, height, colorAt) {
  const rgba = new Uint8ClampedArray(width * height * 4);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const [r, g, b] = colorAt(x, y);
      rgba.set([r, g, b, 255], (y * width + x) * 4);
    }
  }
  return rgba;
}

const toBytes = (parts) => {
  const total = parts.reduce((n, p) => n + p.length, 0);
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const p of parts) { bytes.set(p, offset); offset += p.length; }
  return bytes;
};

test("images with ≤256 colours round-trip exactly", () => {
  // 8 flat colours (multiples of 8 so they survive 5-bit bucketing unchanged)
  const colors = [[0, 0, 0], [248, 0, 0], [0, 248, 0], [0, 0, 248], [248, 248, 0], [0, 248, 248], [248, 0, 248], [248, 248, 248]];
  const width = 97, height = 61; // odd sizes on purpose
  const rgba = solidImage(width, height, (x, y) => colors[(x * 7 + y * 3) % colors.length]);
  const gif = decodeGif(toBytes(assembleGif(width, height, [encodeFrame(rgba, width, height, { dither: false })], [0], [10])));

  assert.equal(gif.signature, "GIF89a");
  assert.equal(gif.frames.length, 1);
  const { palette, indices } = gif.frames[0];
  indices.forEach((index, i) => {
    const expected = rgba.subarray(i * 4, i * 4 + 3);
    assert.deepEqual([...palette.subarray(index * 3, index * 3 + 3)], [...expected], `pixel ${i}`);
  });
});

test("large, colourful frames decode (dictionary resets) with small error", () => {
  const width = 320, height = 240;
  const rgba = solidImage(width, height, (x, y) => [(x * 255) / width, (y * 255) / height, ((x + y) * 3) % 256]);
  for (const dither of [false, true]) {
    const gif = decodeGif(toBytes(assembleGif(width, height, [encodeFrame(rgba, width, height, { dither })], [0], [10])));
    const { palette, indices } = gif.frames[0];
    let error = 0;
    indices.forEach((index, i) => {
      for (let c = 0; c < 3; c++) error += Math.abs(palette[index * 3 + c] - rgba[i * 4 + c]);
    });
    const meanError = error / (width * height * 3);
    assert.ok(meanError < 12, `mean error ${meanError.toFixed(2)} with dither=${dither}`);
  }
});

test("boomerang order reuses frames and the file loops forever", () => {
  const frames = [0, 1, 2, 3].map((n) => encodeFrame(solidImage(8, 8, () => [n * 60, 0, 0]), 8, 8));
  const order = [0, 1, 2, 3, 2, 1];
  const gif = decodeGif(toBytes(assembleGif(8, 8, frames, order, frameDelays(order.length, 25))));
  assert.equal(gif.loops, 0);
  assert.equal(gif.frames.length, 6);
  const reds = gif.frames.map((f) => f.palette[f.indices[0] * 3]);
  assert.deepEqual(reds, [0, 60, 120, 180, 120, 60]);
  assert.ok(gif.frames.every((f) => f.delay === 4));
});

test("frame delays add up without drift", () => {
  const delays = frameDelays(30, 30);
  assert.equal(delays.reduce((a, b) => a + b, 0), 100);
  assert.deepEqual([...new Set(delays)].sort(), [3, 4]);
});

test("quantize never returns more than 256 colours", () => {
  const rgba = solidImage(64, 64, (x, y) => [x * 4, y * 4, (x * y) % 256]);
  const { palette, indices } = quantize(rgba, 64, 64, false);
  assert.equal(palette.length, 768);
  assert.ok(Math.max(...indices) <= 255);
});
