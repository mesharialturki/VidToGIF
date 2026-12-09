// Parses every JavaScript module in web/js so syntax errors fail CI early.
import { readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { execFileSync } from "node:child_process";

const files = [];
const walk = (dir) => {
  for (const name of readdirSync(dir)) {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) walk(path);
    else if (path.endsWith(".js")) files.push(path);
  }
};
walk("web/js");

let failed = 0;
for (const file of files) {
  try {
    execFileSync(process.execPath, ["--check", file], { stdio: "pipe" });
  } catch (error) {
    failed++;
    console.error(`✗ ${file}\n${error.stderr}`);
  }
}
console.log(`${files.length - failed}/${files.length} modules OK`);
process.exit(failed ? 1 : 0);
