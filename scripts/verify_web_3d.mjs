// Opens the website in headless Chromium and shows one exercise's 3D card.
import { chromium } from "playwright";
const out = "smoke-out/web";
const browser = await chromium.launch({ args: ["--use-gl=angle", "--use-angle=swiftshader", "--enable-unsafe-swiftshader"] });
const page = await browser.newPage({ viewport: { width: 420, height: 900 }, deviceScaleFactor: 2 });
const logs = [];
page.on("console", (m) => logs.push(`${m.type()}: ${m.text()}`));
page.on("pageerror", (e) => logs.push(`pageerror: ${e.message}`));
await page.goto("http://localhost:8123/index.html");
await page.waitForTimeout(4000);
await page.screenshot({ path: `${out}/01_home.png` });
const res = await page.evaluate(async () => {
  const D = await import("/web/js/gym-data.js");
  await D.loadCatalogue();
  const { showExercise } = await import("/web/js/screens/exercise.js");
  showExercise("Barbell Bench Press - Medium Grip");
  return { list: D.catalogue().length, has: !!D.find3d("Barbell Bench Press - Medium Grip") };
});
logs.push("eval: " + JSON.stringify(res));
for (let i = 0; i < 20; i++) {
  await page.waitForTimeout(2000);
  const loading = await page.locator("text=Loading the 3D model").count();
  if (!loading) break;
}
await page.waitForTimeout(3000);
await page.screenshot({ path: `${out}/02_exercise_3d.png` });
const chip = page.locator("button, .chip", { hasText: "Elbows flare out" }).first();
if (await chip.count()) { await chip.click(); await page.waitForTimeout(3000); await page.screenshot({ path: `${out}/03_mistake.png` }); }
const fem = page.locator("button, .chip", { hasText: "Female" }).first();
if (await fem.count()) { await fem.click(); await page.waitForTimeout(8000); await page.screenshot({ path: `${out}/04_female.png` }); }
// The list's thumbnails and How to
await page.evaluate(async () => {
  const { thumb } = await import("/web/js/screens/gym-kit.js");
  const D = await import("/web/js/gym-data.js");
  const box = document.createElement("div");
  box.id = "thumbs"; box.style.cssText = "position:fixed;inset:0;z-index:99999;background:#111;display:flex;flex-wrap:wrap;gap:8px;padding:8px";
  for (const n of ["Pushups", "Butterfly", "Dumbbell Incline Bench Press", "Barbell Bench Press - Medium Grip", "Dumbbell Bicep Curl", "Machine Leg Press"]) box.append(thumb(D.find(n) || D.custom(n), 96));
  document.body.append(box);
});
await page.waitForTimeout(5000);
await page.screenshot({ path: `${out}/05_thumbs.png` });
await page.evaluate(() => document.getElementById("thumbs").remove());
const how = page.locator("text=How to").first();
if (await how.count()) { await how.click(); await page.waitForTimeout(9000); await page.screenshot({ path: `${out}/06_howto.png` }); }
const fs = await import("node:fs");
fs.writeFileSync(`${out}/console.txt`, logs.join("\n"));
await browser.close();
