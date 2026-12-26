// Renders a still of every 3D exercise (male body, a third of the way through the rep, its muscles in red)
// into data3d/thumbs/<id>.jpg, for the thumbnails in Forge's exercise lists.
import { chromium } from "playwright";
import fs from "node:fs";
const catalog = JSON.parse(fs.readFileSync("data3d/data/catalog.json", "utf8"));
fs.mkdirSync("data3d/thumbs", { recursive: true });
const browser = await chromium.launch({ args: ["--use-gl=angle", "--use-angle=swiftshader", "--enable-unsafe-swiftshader"] });
const page = await browser.newPage({ viewport: { width: 320, height: 320 }, deviceScaleFactor: 1 });
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
await page.goto("http://localhost:8123/scripts/thumbs.html");
await page.waitForFunction(() => window.ready === true);
const canvas = page.locator("#c");
let done = 0, failed = [];
for (const e of catalog) {
  try {
    await page.evaluate(([id, shares]) => window.still(id, 0.3, shares), [e.id, e.muscles.map((m) => 0.8 * m.share)]);
    await canvas.screenshot({ path: `data3d/thumbs/${e.id}.jpg`, type: "jpeg", quality: 82 });
    done++;
  } catch (err) {
    failed.push(`${e.id}: ${err.message.split("\n")[0]}`);
  }
  if (done % 50 === 0) console.log(`${done} of ${catalog.length}`);
}
console.log(`rendered ${done}, failed ${failed.length}`);
fs.writeFileSync("data3d/thumbs-report.txt", [`rendered ${done} of ${catalog.length}`, ...failed, ...errors.slice(0, 20)].join("\n"));
await browser.close();
