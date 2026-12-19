// The game layer on Rank (Achievements.kt): today's quests and the badges, worked out from what Forge
// already records. Nothing here gives XP of its own; a quest's reward is the XP that action already
// earns (labors, the reflection) or, for the rest, progress towards a badge.

export function quests(f) {
  const list = [
    { title: "Clear today's labors", progress: `${f.laborsDone}/${f.laborsTotal}`, done: f.laborsTotal > 0 && f.laborsDone === f.laborsTotal, reward: `+${f.laborXp} XP`, xp: true },
    { title: "Write today's reflection", progress: f.reflectedToday ? "done" : "tonight", done: f.reflectedToday, reward: "+15 XP", xp: true },
    { title: "Finish a focus session", progress: f.focusedToday ? "done" : "0/1", done: f.focusedToday, reward: "Deep diver", xp: false },
    { title: "Train", progress: f.trainedToday ? "logged" : "not yet", done: f.trainedToday, reward: "Gym rat", xp: false },
  ];
  if (f.proteinGoal > 0) list.push({ title: "Hit your protein", progress: `${f.proteinEaten}/${f.proteinGoal} g`, done: f.proteinEaten >= f.proteinGoal, reward: "Fuelled", xp: false });
  return list;
}

export function badges(f) {
  return [
    ["First blood", "Finish your first labor", "1", f.everDidALabor ? 1 : 0, 1],
    ["Spark", "A 3-day streak", "3d", f.bestStreak, 3],
    ["Week warrior", "A 7-day streak", "7d", f.bestStreak, 7],
    ["Unbroken", "A 30-day streak", "30d", f.bestStreak, 30],
    ["Deep diver", "10 hours of focus", "10h", Math.floor(f.focusMinutes / 60), 10],
    ["Gym rat", "20 workouts logged", "20", f.workouts, 20],
    ["Fuelled", "Meals logged on 14 days", "14", f.fuelDays, 14],
    ["Philosopher", "30 reflections", "30", f.reflections, 30],
    ["Golden", "Reach Gold (2,000 XP)", "Au", f.totalXp, 2000],
  ].map(([name, about, mark, have, need]) => ({ name, about, mark, have, need, unlocked: have >= need, fraction: need ? Math.min(1, have / need) : 1 }));
}

/** The longest run of consecutive days among yyyy-mm-dd dates, in any order. */
export function bestStreak(dates) {
  const days = [...new Set(dates)].map((s) => { const [y, m, d] = s.split("-").map(Number); return Math.round(Date.UTC(y, m - 1, d) / 86400000); })
    .filter(Number.isFinite).sort((a, b) => a - b);
  let best = 0, run = 0, prev = null;
  for (const d of days) {
    run = prev !== null && d === prev + 1 ? run + 1 : 1;
    best = Math.max(best, run);
    prev = d;
  }
  return best;
}
