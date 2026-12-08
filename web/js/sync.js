// Two-way sync with the phone through Firestore, in the phone's own format (SyncEngine.kt):
// users/{uid}/{table}/{doc} = { v: columns, u: epoch ms, d: deleted, dev: device }.
// A row changed here since the last sync goes up; a document changed elsewhere comes down
// unless this browser also changed that row, in which case this edit wins and goes up next.
// Rows every device makes for itself (a day's labors and stats, starter routines) share an id.
import * as S from "./store.js";
import * as L from "./logic.js";
import { FIREBASE } from "./firebase-config.js";

const OVERLAP_MS = 10 * 60_000;
const ORDER = Object.keys(S.TABLES);
const truthy = (v) => v === true || v === 1 || v === "1" || v === "true";

const MERGE = {
  labors: (l, r) => ({ ...r, done: truthy(l.done) || truthy(r.done) ? 1 : 0 }),
  daily_stats: (l, r) => ({
    ...r,
    reflectionDone: truthy(l.reflectionDone) || truthy(r.reflectionDone) ? 1 : 0,
    auditDone: truthy(l.auditDone) || truthy(r.auditDone) ? 1 : 0,
    briefDone: truthy(l.briefDone) || truthy(r.briefDone) ? 1 : 0,
    moodScore: (r.moodScore ?? -1) >= 0 ? r.moodScore : l.moodScore,
  }),
};

/** Which rows go up (SyncEngine's where clauses): running workouts and their sets stay here. */
function shareable(t, row) {
  if (row._del) return true;
  switch (t) {
    case "xp_events": return row.source !== "labor";
    case "time_tracks": return row.endTime != null;
    case "workouts": return row.endedAt != null;
    case "gym_sets": { const w = S.get("workouts", row.workoutId); return !!w && w.endedAt != null; }
    case "exercise_notes": { if (row.workoutId == null) return true; const w = S.get("workouts", row.workoutId); return !!w && w.endedAt != null; }
    default: return true;
  }
}

function same(a, b) {
  const keys = new Set([...Object.keys(a), ...Object.keys(b)]);
  for (const k of keys) {
    const x = a[k] ?? null, y = b[k] ?? null;
    if (x !== y && !(typeof x === "number" && typeof y === "number" && Math.abs(x - y) < 1e-9)) return false;
  }
  return true;
}

function deviceId() {
  let id = S.prefs.get("sync_device");
  if (!id) { id = "web-" + S.uuid().replace(/-/g, "").slice(0, 12); S.prefs.set("sync_device", id); }
  return id;
}

/**
 * One full sync against a backend: { pull(table, since) → [{id, data}], commit(table, [[id, data]]) }.
 * Kept apart from Firebase so it can be tested with a stand-in.
 */
export async function syncWith(backend, { now = () => Date.now() } = {}) {
  const device = deviceId();
  let pushed = 0, pulled = 0, deleted = 0;
  const touchedDates = new Set();

  for (const t of ORDER) {
    // ── pull ──
    const since = S.prefs.get("pull_" + t, 0);
    const docs = await backend.pull(t, Math.max(0, since - OVERLAP_MS));
    let maxU = since;
    const remoteLaborDates = new Set();
    for (const { id, data } of docs) {
      const u = Number(data.u || 0);
      maxU = Math.max(maxU, u);
      const local = S.rawGet(t, id);
      if (data.d === true) {
        S.noteTomb(t, id);
        if (local && (local._local || !S.pending(local))) {
          if (!local._del && local.date) touchedDates.add(local.date);
          S.dropRemote(t, id); deleted++;
        }
        continue;
      }
      const v = data.v || {};
      if (t === "labors" && v.date) remoteLaborDates.add(v.date);
      if (t === "labors" || t === "xp_events") { if (v.date) touchedDates.add(v.date); }
      if (!local) { S.putRemote(t, id, v); pulled++; continue; }
      if (local._local || (S.pending(local) && !local._known)) {
        // The same row made on both sides before they met: combine them.
        const mine = S.remoteForm(t, local);
        const merged = MERGE[t] ? MERGE[t](mine, v) : v;
        S.putMerged(t, id, merged, !same(merged, v));
        pulled++;
        continue;
      }
      if (S.pending(local)) continue; // changed here since: this edit wins and goes up
      if (!same(S.remoteForm(t, local), { ...S.DEFAULTS[t], ...v })) { S.putRemote(t, id, v); pulled++; }
    }
    // The phone's list for a day wins over this browser's untouched starter list.
    if (t === "labors") remoteLaborDates.forEach((d) => L.dropLocalDay(d));
    // Day totals come from the synced labors and XP, before daily_stats goes up.
    if (t === "daily_stats") touchedDates.forEach((d) => L.refreshDay(d));

    // ── push ──
    const writes = [];
    const sent = [];
    const stamp = now();
    for (const row of S.rawRows(t)) {
      if (!S.pending(row) || !shareable(t, row)) continue;
      if (row._del) {
        if (row._known) writes.push([row.id, { v: {}, u: stamp, d: true, dev: device }]);
      } else {
        writes.push([row.id, { v: S.remoteForm(t, row), u: stamp, d: false, dev: device }]);
      }
      sent.push([row.id, row._rev]);
    }
    if (writes.length) await backend.commit(t, writes);
    sent.forEach(([id, rev]) => S.markPushed(t, id, rev));
    pushed += writes.length;
    S.prefs.set("pull_" + t, maxU);
  }

  // ── small settings: verdicts and Fuel goals ──
  const since = S.prefs.get("pull_kv", 0);
  const docs = await backend.pull("kv", Math.max(0, since - OVERLAP_MS));
  let maxU = since;
  for (const { id, data } of docs) {
    maxU = Math.max(maxU, Number(data.u || 0));
    if (typeof data.s !== "string") continue;
    const e = S.kvStore.raw().find((x) => x.id === id);
    const pend = e && e._rev !== e._pushed;
    if (!pend && e?.s !== data.s) { S.kvStore.putRemote(id, data.s); pulled++; }
    else if (!pend) S.kvStore.markPushed(id, e._rev);
  }
  const kvWrites = [];
  const kvSent = [];
  const stamp = now();
  S.kvStore.raw().forEach((e) => {
    if (e._rev === e._pushed) return;
    kvWrites.push([e.id, { s: e.s, u: stamp, dev: device }]);
    kvSent.push([e.id, e._rev]);
  });
  if (kvWrites.length) await backend.commit("kv", kvWrites);
  kvSent.forEach(([id, rev]) => S.kvStore.markPushed(id, rev));
  pushed += kvWrites.length;
  S.prefs.set("pull_kv", maxU);
  return { pushed, pulled, deleted };
}

/** After switching accounts: nothing here has been synced to the new one. */
export function forgetSync() {
  S.forgetSync();
  for (const t of ORDER) S.prefs.remove("pull_" + t);
  S.prefs.remove("pull_kv");
}

// ── Firebase ──

let fb = null;      // the SDK module
let app = null, auth = null, fs = null;
let user = null;
let busy = false;
let again = false;
const watchers = new Set();
let timer = 0;

export const state = () => ({
  ready: !!auth,
  user: user ? { email: user.email, name: user.displayName, photo: user.photoURL } : null,
  wanted: !!S.prefs.get("sync_on", false),
  busy,
  lastSync: S.prefs.get("sync_last", 0),
  error: S.prefs.get("sync_error", null),
});
export function watch(fn) { watchers.add(fn); return () => watchers.delete(fn); }
const tell = () => watchers.forEach((fn) => { try { fn(state()); } catch (e) { console.error(e); } });

function config() {
  const custom = S.prefs.get("firebase_config", null);
  return custom && custom.apiKey ? { ...FIREBASE, ...custom } : FIREBASE;
}

let loading = null;
function load() {
  loading ||= loadOnce().catch((e) => { loading = null; throw e; });
  return loading;
}
async function loadOnce() {
  fb = await import("./vendor/firebase.js");
  app = fb.initializeApp(config());
  auth = fb.getAuth(app);
  fs = fb.initializeFirestore(app, { ignoreUndefinedProperties: true });
  await new Promise((resolve) => {
    const stop = fb.onAuthStateChanged(auth, (u) => { user = u; stop(); resolve(); });
  });
  fb.onAuthStateChanged(auth, (u) => { user = u; tell(); });
  try { await fb.getRedirectResult(auth); } catch (e) { S.prefs.set("sync_error", friendly(e)); }
}

function backend(uid) {
  return {
    async pull(t, since) {
      const q = fb.query(fb.collection(fs, "users", uid, t), fb.where("u", ">=", since));
      const snap = await fb.getDocsFromServer(q);
      return snap.docs.map((d) => ({ id: d.id, data: d.data() }));
    },
    async commit(t, writes) {
      for (let i = 0; i < writes.length; i += 400) {
        const batch = fb.writeBatch(fs);
        writes.slice(i, i + 400).forEach(([id, data]) => batch.set(fb.doc(fs, "users", uid, t, id), data));
        await batch.commit();
      }
    },
  };
}

function friendly(e) {
  const code = e?.code || "";
  if (code.includes("unauthorized-domain")) return "This website isn't allowed to sign in yet. Add it under Authentication → Settings → Authorized domains in the Firebase console.";
  if (code.includes("api-key") || code.includes("app-not-authorized") || code.includes("API_KEY")) return "Firebase turned down this website's key. Register a web app in the Firebase console and paste its config under Sync settings.";
  if (code.includes("popup-closed") || code.includes("cancelled-popup")) return "Sign-in was closed before it finished.";
  if (code.includes("permission-denied")) return "Firestore turned the sync down (permission denied). Check the Firestore rules allow your own users/{uid} data.";
  if (code.includes("unavailable") || code.includes("network")) return "No connection. Forge will sync when you're back online.";
  return e?.message || String(e);
}

/** Runs one sync now. Safe to call often; one runs at a time. */
export async function syncNow() {
  if (!user || !fs) return null;
  if (busy) { again = true; return null; }
  busy = true; tell();
  try {
    const last = S.prefs.get("sync_uid", null);
    if (last && last !== user.uid) forgetSync();
    S.prefs.set("sync_uid", user.uid);
    const report = await syncWith(backend(user.uid));
    S.prefs.set("sync_last", Date.now());
    S.prefs.remove("sync_error");
    return report;
  } catch (e) {
    console.warn("Forge sync:", e);
    S.prefs.set("sync_error", friendly(e));
    return null;
  } finally {
    busy = false; tell();
    if (again) { again = false; setTimeout(syncNow, 500); }
  }
}

/** At start: if this browser was signed in, sync first (briefly), then keep syncing. */
export async function start() {
  if (!S.prefs.get("sync_on", false)) return;
  try {
    await Promise.race([
      (async () => { await load(); await syncNow(); })(),
      new Promise((r) => setTimeout(r, 6000)),
    ]);
  } catch (e) {
    S.prefs.set("sync_error", friendly(e));
  }
  schedule();
}

function schedule() {
  clearInterval(timer);
  timer = setInterval(() => { if (document.visibilityState === "visible") syncNow(); }, 5 * 60_000);
}

let changeTimer = 0;
S.onChange(() => {
  if (!user || busy) return;
  clearTimeout(changeTimer);
  changeTimer = setTimeout(syncNow, 15_000);
});
document.addEventListener("visibilitychange", () => {
  if (!user) return;
  if (document.visibilityState === "hidden") { clearTimeout(changeTimer); syncNow(); }
  else syncNow();
});

/** Loads Firebase ahead of a tap on Sign in, so the sign-in window opens straight from the tap. */
export function preload() { load().then(tell).catch(() => {}); }

export async function signIn() {
  try {
    await load();
    const provider = new fb.GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    try {
      await fb.signInWithPopup(auth, provider);
    } catch (e) {
      if (String(e?.code).includes("popup-blocked")) { S.prefs.set("sync_on", true); await fb.signInWithRedirect(auth, provider); return; }
      throw e;
    }
    S.prefs.set("sync_on", true);
    S.prefs.remove("sync_error");
    tell();
    await syncNow();
    L.ensureTodayLabors();
    schedule();
  } catch (e) {
    S.prefs.set("sync_error", friendly(e));
    tell();
  }
}

export async function signOut() {
  if (auth) await fb.signOut(auth);
  user = null;
  S.prefs.set("sync_on", false);
  clearInterval(timer);
  tell();
}
