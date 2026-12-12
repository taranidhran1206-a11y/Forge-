// Physique check: progress photos kept in this browser, and Hercules' read on them (PhysiqueUi.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import * as D from "../gym-data.js";
import * as G from "../gemini.js";
import { h, label, body, card, primary, accent, dialog, confirm, toast, sheet } from "../ui.js";
import { finishedSets } from "./exercise.js";

const POSES = ["Front", "Side", "Back"];
const shots = () => S.prefs.get("physique_shots", []);
/** Hercules' reads from here and your other devices (kv physique_reads, sync/CrossDevice.kt); photos stay where they were taken. */
const reads = () => {
  let synced = [];
  try { synced = JSON.parse(S.kvStore.get("physique_reads") || "[]"); } catch { /* not there yet */ }
  const seen = new Set();
  return [...S.prefs.get("physique_reads", []), ...synced]
    .filter((r) => r && r.date && r.text && !seen.has(r.date + "\n" + r.text) && seen.add(r.date + "\n" + r.text))
    .sort((a, b) => (a.date < b.date ? 1 : a.date > b.date ? -1 : 0))
    .slice(0, 30);
};

export function openPhysique() {
  const sh = sheet("Physique check", "Progress photos");
  const box = h("div");
  sh.page.append(box);
  const fileInput = h("input", { type: "file", accept: "image/*", hidden: true });
  sh.page.append(fileInput);
  fileInput.addEventListener("change", async () => {
    const f = fileInput.files?.[0];
    fileInput.value = "";
    if (!f) return;
    choosePose(async (pose) => {
      const img = await G.jpegOf(f, 1400);
      const key = "physique_" + Date.now();
      await S.putFile(key, img.blob);
      const latest = S.all("body_weights").sort((a, b) => b.date.localeCompare(a.date))[0];
      S.prefs.set("physique_shots", [...shots(), { key, date: L.today(), pose, weightKg: latest?.kg ?? null }]);
      draw();
    });
  });

  const tileFor = (s) => {
    const img = h("img", { alt: `${s.pose}, ${s.date}`, style: { width: "100%", height: "100%", objectFit: "cover", borderRadius: "14px", background: "#1E1E1E" } });
    S.getFile(s.key).then((b) => { if (b) img.src = URL.createObjectURL(b); });
    return h("div", { style: { position: "relative", height: "260px" } }, img,
      h("div.sub", { style: { position: "absolute", left: "8px", bottom: "8px", background: "#000a", padding: "2px 8px", borderRadius: "8px", color: "#F5F5F5" } }, `${s.pose} · ${L.fmtMonthDay(L.parseIso(s.date))}`));
  };

  const draw = () => {
    box.replaceChildren();
    const all = shots();
    box.append(primary("Add today's photos", () => fileInput.click()));
    box.append(h("div.sub", { style: { paddingBottom: "16px" } }, "Same spot, same light, relaxed and flexed if you like. Front, side and back. Photos stay in this browser."));
    if (!all.length) { box.append(card(body("No photos yet. Take a baseline today, then one every 2 to 4 weeks."))); return; }
    const dates = [...new Set(all.map((s) => s.date))].sort();
    if (dates.length >= 2) {
      box.append(label("First vs latest"));
      const pose = POSES.find((p) => all.some((s) => s.date === dates[0] && s.pose === p) && all.some((s) => s.date === dates[dates.length - 1] && s.pose === p));
      if (pose) {
        const a = all.find((s) => s.date === dates[0] && s.pose === pose);
        const b = [...all].reverse().find((s) => s.date === dates[dates.length - 1] && s.pose === pose);
        box.append(h("div.two", { style: { marginBottom: "18px" } }, tileFor(a), tileFor(b)));
      } else box.append(h("div.sub", { style: { paddingBottom: "12px" } }, "Take the same pose as your first photos to compare them."));
    }
    box.append(accent(dates.length >= 2 ? "Ask Hercules what's changed" : "Ask Hercules for a baseline read", () => confirm("Send photos to Gemini?",
      `Hercules needs to see them. This sends your ${dates.length >= 2 ? "first and latest" : "latest"} front photo (or whichever pose you have) to Google's Gemini for this one read. Nothing else leaves this browser.`,
      "Send", () => analyse(draw))));
    const rs = reads();
    if (rs.length) {
      box.append(label("Hercules' reads"));
      rs.slice(0, 5).forEach((r) => box.append(card(label(L.prettyDate(r.date), { marginBottom: "4px" }), body(r.text))));
    }
    box.append(label("All photos"));
    const grid = h("div", { style: { display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(140px, 1fr))", gap: "8px" } });
    [...all].reverse().forEach((s) => {
      const t = tileFor(s);
      t.style.height = "200px";
      t.style.cursor = "pointer";
      t.addEventListener("click", () => confirm("Delete this photo?", `${s.pose}, ${L.prettyDate(s.date)}`, "Delete", () => {
        S.deleteFile(s.key);
        S.prefs.set("physique_shots", shots().filter((x) => x.key !== s.key));
        draw();
      }, "Keep"));
      grid.append(t);
    });
    box.append(grid);
  };
  draw();
}

function choosePose(done) {
  dialog({ title: "Which pose?", items: POSES.map((p) => [p, () => done(p)]) });
}

async function analyse(done) {
  const all = shots();
  const dates = [...new Set(all.map((s) => s.date))].sort();
  if (!dates.length) return;
  const pickOn = (d) => { const l = all.filter((s) => s.date === d); return l.find((s) => s.pose === "Front") || l[0]; };
  const first = pickOn(dates[0]), last = pickOn(dates[dates.length - 1]);
  const single = first.key === last.key;
  toast("Hercules is looking…", { long: true });
  try {
    const since = Date.now() - 28 * 86400000;
    const sets = finishedSets().filter((s) => s.startedAt >= since);
    const groups = D.recovery(sets).filter((x) => x.hardSets > 0).sort((a, b) => b.hardSets - a.hardSets).map((x) => `${x.group} ${D.plain(x.hardSets)} sets`).join(", ");
    const context = `Last 4 weeks of training: ${new Set(sets.map((s) => s.workoutId)).size} workouts; sets per muscle: ${groups || "none logged"}.`;
    const wt = (s) => (s.weightKg ? `, ${D.kg(s.weightKg)}` : "");
    const photo = async (s) => { const b = await S.getFile(s.key); return b ? G.jpegOf(b, 1024) : null; };
    const parts = [single ? `Baseline photo (${first.pose}, ${first.date}${wt(first)}):` : `Photo 1, earlier (${first.pose}, ${first.date}${wt(first)}):`];
    const a = await photo(first); if (a) parts.push(a);
    if (!single) { parts.push(`Photo 2, latest (${last.pose}, ${last.date}${wt(last)}):`); const b = await photo(last); if (b) parts.push(b); }
    parts.push(context);
    const system = `You are Hercules, a straight-talking but respectful strength coach in the Forge app.
You look at progress photos of the user, a young man training at the gym, and give a short physique read.
${single ? "Describe his starting point" : "Describe what visibly changed between the photos"}: muscle development by area
(shoulders, chest, arms, back, core, legs) and posture. Say which areas look like they're lagging compared with the
rest, and give 2-3 concrete training focuses for the next 4 weeks that fit his logged training.
Be honest and specific, never insulting, no body-fat guesses, no diet numbers, no medical claims.
If the photos are too dark, blurry or don't show a body, say what to fix instead.
Plain text, under 140 words, no markdown, no lists with symbols; short sentences.`;
    const text = (await G.ask(system, parts, { temperature: 0.5, maxTokens: 2000 })).trim();
    const next = [{ date: L.today(), text }, ...reads()].slice(0, 30);
    S.prefs.set("physique_reads", next);
    S.kvStore.set("physique_reads", JSON.stringify(next.map((r) => ({ date: r.date, text: r.text }))));
    done();
  } catch (e) {
    toast(`Couldn't get a read: ${e.message}`, { long: true });
  }
}

