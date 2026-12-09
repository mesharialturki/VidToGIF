// End-to-end test of the Android app on an emulator.
// Drives the app's WebView through the Chrome DevTools Protocol:
// open two videos → check they merge → create a GIF and a video → save both to the Gallery.
//
// Usage (after `adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>`):
//   node tests/android/smoke-test.mjs <video1> <video2> <outputDir>
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";

const [videoA, videoB, outDir = "."] = process.argv.slice(2);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const results = [];
const problems = [];

function screenshot(name) {
  try {
    writeFileSync(join(outDir, `${name}.png`), execFileSync("adb", ["exec-out", "screencap", "-p"], { maxBuffer: 64 << 20 }));
  } catch { /* screenshots are best effort */ }
}

/* ---------- Connect to the WebView ---------- */

async function findPage() {
  for (let i = 0; i < 30; i++) {
    try {
      const targets = await (await fetch("http://127.0.0.1:9222/json")).json();
      const page = targets.find((t) => t.type === "page" && t.url.includes("appassets.androidplatform.net"));
      if (page) return page;
    } catch { /* not ready yet */ }
    await sleep(1000);
  }
  throw new Error("Could not find the app's WebView over DevTools");
}

const page = await findPage();
const ws = new WebSocket(page.webSocketDebuggerUrl);
let nextId = 0;
const pending = new Map();
ws.onmessage = ({ data }) => {
  const msg = JSON.parse(data);
  if (msg.id && pending.has(msg.id)) {
    pending.get(msg.id)(msg);
    pending.delete(msg.id);
  } else if (msg.method === "Runtime.exceptionThrown") {
    const d = msg.params.exceptionDetails;
    problems.push(`exception: ${d.exception?.description ?? d.text} ${d.url ?? ""}`);
  } else if (msg.method === "Runtime.consoleAPICalled" && ["error", "warning"].includes(msg.params.type)) {
    problems.push(`console.${msg.params.type}: ${msg.params.args.map((a) => a.value ?? a.description).join(" ")}`);
  } else if (msg.method === "Log.entryAdded" && ["error", "warning"].includes(msg.params.entry.level)) {
    problems.push(`log.${msg.params.entry.level}: ${msg.params.entry.text} ${msg.params.entry.url ?? ""}`);
  }
};
await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = reject; });

const send = (method, params = {}) => new Promise((resolve) => {
  const id = ++nextId;
  pending.set(id, resolve);
  ws.send(JSON.stringify({ id, method, params }));
});

async function evaluate(expression) {
  const { result } = await send("Runtime.evaluate", { expression, awaitPromise: true, returnByValue: true });
  if (result?.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description ?? result.exceptionDetails.text);
  return result?.result?.value;
}

async function waitFor(expression, timeoutMs, label) {
  const until = Date.now() + timeoutMs;
  let last;
  while (Date.now() < until) {
    try {
      last = await evaluate(expression);
      if (last) return last;
    } catch (error) {
      last = String(error.message ?? error);
    }
    await sleep(500);
  }
  throw new Error(`Timed out waiting for ${label} (last value: ${JSON.stringify(last)})`);
}

async function step(name, run) {
  const started = Date.now();
  try {
    const detail = await run();
    results.push({ name, ok: true, detail, seconds: (Date.now() - started) / 1000 });
    console.log(`✓ ${name}${detail ? ` — ${detail}` : ""}`);
    return true;
  } catch (error) {
    results.push({ name, ok: false, detail: String(error.message ?? error) });
    console.log(`✗ ${name} — ${error.message ?? error}`);
    screenshot(`failed-${results.length}`);
    return false;
  }
}

const click = (selector) => evaluate(`(() => { const el = document.querySelector(${JSON.stringify(selector)}); if (!el) throw new Error("missing ${selector}"); el.click(); return true; })()`);
const clickText = (container, text) => evaluate(`(() => {
  const el = [...document.querySelectorAll(${JSON.stringify(container)} + " *")].find((n) => n.textContent.trim() === ${JSON.stringify(text)});
  if (!el) throw new Error("missing " + ${JSON.stringify(text)}); el.click(); return true; })()`);

/** Taps "Save to device" and waits for the outcome message. */
async function saveResult() {
  await click("#btn-result-save");
  const message = await waitFor(
    "(m => /Saved|couldn't|Sorry/.test(m) && m)(document.getElementById('result-message').textContent)", 30000, "the save");
  if (!message.includes("Saved")) throw new Error(message);
  return message;
}

/* ---------- The test ---------- */

await send("Runtime.enable");
await send("Log.enable");
await send("Page.enable");
await send("Page.reload", { ignoreCache: true }); // capture problems from the very start
await sleep(4000);

const ua = await evaluate("navigator.userAgent");
console.log(`WebView: ${ua}`);

const started = await step("Editor code starts (filter list is built by JavaScript)", () =>
  waitFor("document.querySelectorAll('.filter-card').length", 15000, "filter cards").then((n) => `${n} filters`));

if (started) {
  await step("Open two videos at once", async () => {
    const files = [videoA, videoB].map((path, i) => [basename(path), readFileSync(path).toString("base64"), 1_700_000_000_000 + i * 5000]);
    await evaluate(`(() => {
      const files = ${JSON.stringify(files)}.map(([name, b64, lastModified]) => {
        const bin = atob(b64), bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
        return new File([bytes], name, { type: "video/mp4", lastModified });
      });
      const dt = new DataTransfer();
      files.forEach((f) => dt.items.add(f));
      const input = document.getElementById("open-files");
      input.files = dt.files;
      input.dispatchEvent(new Event("change"));
      return true;
    })()`);
    return waitFor("!document.getElementById('editor').hidden && 'editor shown'", 30000, "the editor");
  });

  await step("Clips are merged into one timeline", () =>
    waitFor(`import('./js/media/timeline.js').then(({ timeline: t }) =>
      t.clips.length === 2 && t.clips.map((c) => c.name + " " + c.width + "x" + c.height).join(" + ") + " = " + t.duration.toFixed(1) + " s")`,
    10000, "two clips"));
  screenshot("1-editor");

  await step("Preview plays from clip 1 into clip 2", () =>
    waitFor(`import('./js/media/player.js').then(({ previewPlayer: p }) => p.index === 1 && "reached clip 2 at " + p.time.toFixed(1) + " s")`,
      20000, "the preview to reach clip 2"));

  const gif = await step("Create a GIF of the merged video", async () => {
    await click("#btn-save");
    await clickText("#resolution-chips", "320p");
    await clickText("#fps-chips", "10 fps");
    await click("#btn-create");
    return waitFor("!document.getElementById('result').hidden && document.getElementById('result-info').textContent", 240000, "the GIF");
  });
  screenshot("2-gif-result");

  if (gif) {
    await step("Save the GIF to the Gallery", saveResult);
    await click("#btn-result-back");
  }

  const video = await step("Create a video (MP4) of the merged clips", async () => {
    await click("#btn-save");
    await click("#format-video");
    await clickText("#resolution-chips", "720p");
    await click("#btn-create");
    return waitFor("!document.getElementById('result').hidden && document.getElementById('result-info').textContent", 120000, "the video");
  });
  screenshot("3-video-result");

  if (video) {
    await step("Save the video to the Gallery", saveResult);
  }
}

screenshot("4-final");
writeFileSync(join(outDir, "results.json"), JSON.stringify({ userAgent: ua, results, problems }, null, 2));
console.log("\nProblems reported by the page:");
for (const p of problems) console.log(`  ${p}`);
if (!problems.length) console.log("  none");
ws.close();
process.exit(results.every((r) => r.ok) ? 0 : 1);
