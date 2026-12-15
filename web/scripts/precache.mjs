// After `vite build`: list every built file for the service worker and stamp the build id into sw.js.
import { readdirSync, statSync, readFileSync, writeFileSync } from "node:fs";
import { join, relative } from "node:path";

const dist = new URL("../dist/", import.meta.url).pathname;
const files = [];
(function walk(d) {
  for (const n of readdirSync(d)) {
    const p = join(d, n);
    if (statSync(p).isDirectory()) walk(p);
    else files.push(relative(dist, p).split("\\").join("/"));
  }
})(dist);
const list = files.filter((f) => f !== "sw.js" && f !== "precache.json" && !f.startsWith("screenshots/")); // store screenshots are not needed offline
const build = Date.now().toString(36);
writeFileSync(join(dist, "precache.json"), JSON.stringify(["./", ...list.map((f) => "./" + f)]));
const swPath = join(dist, "sw.js");
writeFileSync(swPath, readFileSync(swPath, "utf8").replace("__BUILD__", build));
console.log(`precache: ${list.length} files, build ${build}`);
