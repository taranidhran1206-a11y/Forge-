// Forge's data in the browser: the same tables as the phone (Room), kept in IndexedDB.
// Rows are keyed by their Firestore document id, so syncing needs no id translation.
//
// Row bookkeeping (never synced):
//   _rev     bumps on every local change
//   _pushed  the _rev last sent to the cloud (a row is pending while they differ)
//   _known   the cloud has this document (pushed or pulled)
//   _del     deleted here, tombstone not sent yet
//   _local   made by the website on its own (today's starter labors) and not used yet: stays here

import { sha1 } from "./sha1.js";

export const TABLES = {
  labors: { natural: ["date", "name"] },
  xp_events: {},
  reflections: {},
  time_tracks: {},
  coach_messages: {},
  plan_entries: {},
  daily_stats: { natural: ["date"], key: "date" },
  routines: { natural: ["name"] },
  routine_items: { natural: ["routineId", "exercise", "sortOrder"] },
  workouts: {},
  gym_sets: {},
  body_weights: { natural: ["date"] },
  exercise_notes: { natural: ["exercise", "workoutId"] },
  meals: {},
};

/** Column defaults, so rows made here match what Room would write. */
export const DEFAULTS = {
  labors: { name: "", emoji: "", description: "", time: "12:00", timeOfDay: "AFTERNOON", xpReward: 10, done: 0, date: "", sortOrder: 0 },
  xp_events: { amount: 0, source: "", description: "", timestamp: 0, date: "" },
  reflections: { text: "", aiResponse: null, promptUsed: "", date: "", timestamp: 0 },
  coach_messages: { text: "", isUser: 0, timestamp: 0 },
  plan_entries: { input: "", output: "", timestamp: 0, date: "" },
  daily_stats: { date: "", laborsCompleted: 0, laborsTotal: 0, focusMinutes: 0, reflectionDone: 0, auditDone: 0, briefDone: 0, streakCount: 0, moodScore: -1, totalXp: 0 },
  routines: { name: "", notes: "", sortOrder: 0, updatedAt: 0 },
  routine_items: { routineId: null, exercise: "", bodyPart: "", sets: 3, repsLow: 8, repsHigh: 12, restSec: 90, sortOrder: 0, superset: 0, notes: "" },
  workouts: { name: "", date: "", startedAt: 0, endedAt: null, routineId: null },
  gym_sets: { workoutId: null, exercise: "", bodyPart: "", weightKg: 0, reps: 0, timestamp: 0, setType: "normal", durationSec: 0, done: 1, position: 0, rpe: 0, superset: 0 },
  body_weights: { date: "", kg: 0, timestamp: 0 },
  exercise_notes: { exercise: "", workoutId: null, text: "", updatedAt: 0 },
  meals: { date: "", time: 0, meal: "snack", name: "", kcal: 0, protein: 0, carbs: 0, fat: 0, fiber: 0, source: "manual", items: "[]", photo: "", healthScore: 0, note: "" },
};

const DB_NAME = "forge";
const DB_VERSION = 1;
const data = {};           // table -> Map(id -> row)
const kv = new Map();      // id -> {id, s, _rev, _pushed, _known}
let db = null;
let queue = new Map();     // "table/id" -> row | null (delete)
let flushing = false;
const listeners = new Set();
let changed = new Set();
let notifyTimer = 0;

for (const t of Object.keys(TABLES)) data[t] = new Map();

function idb() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const d = req.result;
      if (!d.objectStoreNames.contains("rows")) d.createObjectStore("rows");
      if (!d.objectStoreNames.contains("kv")) d.createObjectStore("kv");
      if (!d.objectStoreNames.contains("files")) d.createObjectStore("files");
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function open() {
  try {
    db = await idb();
    const [rows, keys, kvs] = await new Promise((resolve, reject) => {
      const tx = db.transaction(["rows", "kv"], "readonly");
      const a = tx.objectStore("rows").getAll();
      const b = tx.objectStore("rows").getAllKeys();
      const c = tx.objectStore("kv").getAll();
      tx.oncomplete = () => resolve([a.result, b.result, c.result]);
      tx.onerror = () => reject(tx.error);
    });
    rows.forEach((r, i) => {
      const [t] = String(keys[i]).split("/");
      if (data[t]) data[t].set(r.id, r);
    });
    kvs.forEach((e) => kv.set(e.id, e));
  } catch (e) {
    console.warn("Forge: browser storage unavailable, nothing will be kept", e);
    db = null;
  }
}

function persist(t, id, row) {
  queue.set(t + "/" + id, row);
  if (!flushing) {
    flushing = true;
    setTimeout(flush, 0);
  }
}

async function flush() {
  const batch = queue;
  queue = new Map();
  if (db && batch.size) {
    await new Promise((resolve) => {
      const tx = db.transaction("rows", "readwrite");
      const st = tx.objectStore("rows");
      batch.forEach((row, key) => (row ? st.put(row, key) : st.delete(key)));
      tx.oncomplete = resolve;
      tx.onerror = () => { console.warn("Forge: save failed", tx.error); resolve(); };
    });
  }
  flushing = false;
  if (queue.size) { flushing = true; setTimeout(flush, 0); }
}

function persistKv(e) {
  if (!db) return;
  const tx = db.transaction("kv", "readwrite");
  tx.objectStore("kv").put(e, e.id);
}

function notify(t) {
  changed.add(t);
  clearTimeout(notifyTimer);
  notifyTimer = setTimeout(() => {
    const tables = changed;
    changed = new Set();
    listeners.forEach((fn) => { try { fn(tables); } catch (e) { console.error(e); } });
  }, 0);
}

/** fn(Set of table names) after any change. Returns an unsubscribe function. */
export function onChange(fn) { listeners.add(fn); return () => listeners.delete(fn); }

const live = (r) => r && !r._del;

export function all(t) {
  const out = [];
  data[t].forEach((r) => { if (live(r)) out.push(r); });
  return out;
}
export function get(t, id) { const r = data[t].get(id); return live(r) ? r : null; }
export function where(t, fn) { return all(t).filter(fn); }
export function first(t, fn) { for (const r of data[t].values()) if (live(r) && fn(r)) return r; return null; }

/** The cloud form of a row: its columns without the bookkeeping (and without the id, except for daily_stats). */
export function remoteForm(t, row) {
  const v = {};
  for (const [k, x] of Object.entries(row)) {
    if (k.startsWith("_") || k === "id") continue;
    v[k] = x;
  }
  return v;
}

/** The shared document id for rows every device makes for itself (SyncEngine.naturalId). */
export function naturalId(t, remote) {
  const cols = TABLES[t].natural;
  if (!cols) return null;
  const s = cols.map((c) => String(remote[c] ?? "").trim().toLowerCase()).join("|");
  return "n_" + sha1(t + "|" + s).slice(0, 24);
}

export function uuid() {
  if (crypto.randomUUID) return crypto.randomUUID();
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === "x" ? r : (r & 3) | 8).toString(16);
  });
}

const tombs = {}; // table -> Set of ids deleted in the cloud (seen while pulling)
export function tombstoned(t, id) { return tombs[t]?.has(id) || false; }
export function noteTomb(t, id) { (tombs[t] ||= new Set()).add(id); }

export function insert(t, values, { local = false } = {}) {
  const row = { ...DEFAULTS[t], ...values };
  let id = values.id;
  if (!id) {
    const nat = naturalId(t, remoteForm(t, row));
    id = nat && !(data[t].has(nat) && live(data[t].get(nat))) ? nat : uuid();
  }
  const prev = data[t].get(id);
  row.id = id;
  row._rev = (prev?._rev || 0) + 1;
  row._pushed = prev?._pushed ?? -1;
  row._known = prev?._known || false;
  if (local) row._local = true;
  data[t].set(id, row);
  persist(t, id, row);
  notify(t);
  return row;
}

export function update(t, id, patch, { silent = false } = {}) {
  const cur = data[t].get(id);
  if (!live(cur)) return null;
  let same = true;
  for (const [k, v] of Object.entries(patch)) if (cur[k] !== v) { same = false; break; }
  if (same) return cur;
  const row = { ...cur, ...patch, _rev: cur._rev + 1 };
  data[t].set(id, row);
  persist(t, id, row);
  if (!silent) notify(t);
  return row;
}

export function remove(t, id) {
  const cur = data[t].get(id);
  if (!cur) return;
  if (cur._known) {
    const row = { id, _del: true, _rev: cur._rev + 1, _pushed: cur._pushed, _known: true };
    data[t].set(id, row);
    persist(t, id, row);
  } else {
    data[t].delete(id);
    persist(t, id, null);
  }
  notify(t);
}

// ── for the sync engine ──

export function rawRows(t) { return [...data[t].values()]; }
export function rawGet(t, id) { return data[t].get(id) || null; }
export function pending(r) { return !r._local && r._rev !== r._pushed; }

/** A document came from the cloud. */
export function putRemote(t, id, values) {
  const row = { ...DEFAULTS[t], ...values, id, _rev: 0, _pushed: 0, _known: true };
  data[t].set(id, row);
  persist(t, id, row);
  notify(t);
  return row;
}
export function putMerged(t, id, values, stillPending) {
  const prev = data[t].get(id);
  const rev = (prev?._rev || 0) + 1;
  const row = { ...DEFAULTS[t], ...values, id, _rev: rev, _pushed: stillPending ? rev - 1 : rev, _known: true };
  data[t].set(id, row);
  persist(t, id, row);
  notify(t);
}
export function dropRemote(t, id) {
  data[t].delete(id);
  persist(t, id, null);
  notify(t);
}
export function markPushed(t, id, rev) {
  const cur = data[t].get(id);
  if (!cur) return;
  if (cur._del) {
    if (cur._rev === rev) { data[t].delete(id); persist(t, id, null); }
    return;
  }
  const row = { ...cur, _pushed: rev, _known: true };
  data[t].set(id, row);
  persist(t, id, row);
}
export function promote(t, id) {
  const cur = data[t].get(id);
  if (!cur || !cur._local) return;
  const row = { ...cur };
  delete row._local;
  data[t].set(id, row);
  persist(t, id, row);
}

// ── small synced settings: verdicts and Fuel goals (SyncEngine.KvSync) ──

export const kvStore = {
  get(id) { return kv.get(id)?.s ?? null; },
  keys() { return [...kv.keys()]; },
  set(id, s) {
    const prev = kv.get(id);
    if (prev && prev.s === s) return;
    const e = { id, s, _rev: (prev?._rev || 0) + 1, _pushed: prev?._pushed ?? -1, _known: prev?._known || false };
    kv.set(id, e);
    persistKv(e);
    notify("kv");
  },
  raw() { return [...kv.values()]; },
  putRemote(id, s) {
    const e = { id, s, _rev: 0, _pushed: 0, _known: true };
    kv.set(id, e);
    persistKv(e);
    notify("kv");
  },
  markPushed(id, rev) {
    const e = kv.get(id);
    if (!e) return;
    const n = { ...e, _pushed: rev, _known: true };
    kv.set(id, n);
    persistKv(n);
  },
};

// ── local-only settings (like the phone's prefs that never sync) ──

export const prefs = {
  get(k, d = null) {
    try { const v = localStorage.getItem("forge2_" + k); return v == null ? d : JSON.parse(v); } catch { return d; }
  },
  set(k, v) { try { localStorage.setItem("forge2_" + k, JSON.stringify(v)); } catch { /* full or blocked */ } },
  remove(k) { try { localStorage.removeItem("forge2_" + k); } catch { /* blocked */ } },
};

// ── files kept only in this browser (meal and physique photos) ──

export function putFile(key, blob) {
  if (!db) return Promise.resolve();
  return new Promise((resolve) => {
    const tx = db.transaction("files", "readwrite");
    tx.objectStore("files").put(blob, key);
    tx.oncomplete = resolve;
    tx.onerror = resolve;
  });
}
export function getFile(key) {
  if (!db) return Promise.resolve(null);
  return new Promise((resolve) => {
    const req = db.transaction("files").objectStore("files").get(key);
    req.onsuccess = () => resolve(req.result || null);
    req.onerror = () => resolve(null);
  });
}
export function deleteFile(key) {
  if (!db) return;
  db.transaction("files", "readwrite").objectStore("files").delete(key);
}

/** Another account: every row and setting here is new to it, and old tombstones mean nothing. */
export function forgetSync() {
  for (const t of Object.keys(TABLES)) {
    for (const r of [...data[t].values()]) {
      if (r._del) { data[t].delete(r.id); persist(t, r.id, null); continue; }
      const row = { ...r, _known: false, _pushed: -1 };
      data[t].set(r.id, row);
      persist(t, r.id, row);
    }
  }
  for (const e of [...kv.values()]) {
    const n = { ...e, _known: false, _pushed: -1 };
    kv.set(e.id, n);
    persistKv(n);
  }
}

/** Wipes everything kept by this website (Sign out and forget). */
export async function wipe() {
  for (const t of Object.keys(TABLES)) data[t].clear();
  kv.clear();
  if (db) {
    await new Promise((resolve) => {
      const tx = db.transaction(["rows", "kv"], "readwrite");
      tx.objectStore("rows").clear();
      tx.objectStore("kv").clear();
      tx.oncomplete = resolve;
      tx.onerror = resolve;
    });
  }
  Object.keys(TABLES).forEach(notify);
}
