<p align="center">
  <img src="docs/images/hero.png" alt="Forge: plan the day, protect your focus, earn your rank. On Android, tablet, web and widgets" width="100%">
</p>

<p align="center">
  <a href="https://github.com/taranidhran1206-a11y/Forge-/releases/latest"><img alt="Download the APK" src="https://img.shields.io/badge/download-v2.5.0%20APK-E53935?style=for-the-badge&logo=android&logoColor=white"></a>
  <a href="https://idyllic-buttercream-e7f30a.netlify.app"><img alt="Open the website" src="https://img.shields.io/badge/open-the%20website-0A0A0A?style=for-the-badge&logo=netlify&logoColor=white"></a>
  <img alt="Android 7.0 and up" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white">
  <img alt="Built with Kotlin and JavaScript" src="https://img.shields.io/badge/Kotlin%20%C2%B7%20JavaScript-7F52FF?style=for-the-badge">
</p>

**Forge** is a discipline companion. It plans your day, protects your focus, logs your training and what you eat,
and has a coach, **Hercules**, who reads your day and tells you the truth about it. Every labor you finish earns XP
and moves you up the rank ladder from Iron to Legend.

It runs on your phone and tablet as an Android app, and in any browser as a website, and the two stay in sync
through your Google account.

<table>
  <tr>
    <td align="center"><img src="docs/images/today.jpg" width="190" alt="Today's plan"><br><sub>Today's plan</sub></td>
    <td align="center"><img src="docs/images/focus-running.jpg" width="190" alt="A focus session"><br><sub>Focus</sub></td>
    <td align="center"><img src="docs/images/gym-active.jpg" width="190" alt="A workout in progress"><br><sub>Gym log</sub></td>
    <td align="center"><img src="docs/images/fuel-day.jpg" width="190" alt="Fuel"><br><sub>Fuel</sub></td>
    <td align="center"><img src="docs/images/coach.jpg" width="190" alt="Hercules the coach"><br><sub>Hercules</sub></td>
  </tr>
</table>

## Contents

- [Today](#today)
- [Focus and the time tracker](#focus-and-the-time-tracker)
- [Gym log](#gym-log)
- [Fuel](#fuel)
- [Hercules: coach, verdict and physique](#hercules-coach-verdict-and-physique)
- [Rank, Reflect and Plan](#rank-reflect-and-plan)
- [Wake-up challenge](#wake-up-challenge)
- [Widgets, lock screen and updates](#widgets-lock-screen-and-updates)
- [Every device, in sync](#every-device-in-sync)
- [Install](#install)
- [Keys](#keys)
- [Version history](#version-history)
- [Under the hood](#under-the-hood)

## Today

Your day as a list of **labors**, grouped into morning, afternoon and evening. Tick one off and it pays out XP.

<table>
  <tr>
    <td align="center"><img src="docs/images/today.jpg" width="230" alt="Labors"><br><sub>Labors by time of day, with XP</sub></td>
    <td align="center"><img src="docs/images/today-tiles.jpg" width="230" alt="Today's tiles"><br><sub>Tiles that light up when live</sub></td>
    <td align="center"><img src="docs/images/web-desktop.jpg" width="330" alt="Today on the website"><br><sub>The same day on the website</sub></td>
  </tr>
</table>

- **Labors you set yourself.** Add and edit them, each with its own XP, and pick when it belongs: morning,
  afternoon, evening or anytime (Forge guesses from the name, so *Morning stretch* lands in the morning). The next
  one is highlighted, and labors like *Deep Work Block* start a focus session straight from the list.
- **A light terminal touch**: your prompt over the date (`forge:~/today $`), `$ labors --today` with what you've
  earned and what's still on the table, and `# MORNING` headings. The icons, tiles and checkboxes stay as they were.
- **A week strip and a streak.** Every day you finish your labors keeps the flame going.
- **Tiles** for Focus, the gym log, Fuel, Hercules' verdict, the wake-up challenge, Plan and Physique. They change to
  show what's happening: a running timer, today's workout, calories left.
- **Shield wall**: a line under the tiles to keep you honest.

## Focus and the time tracker

<table>
  <tr>
    <td align="center"><img src="docs/images/focus-running.jpg" width="200" alt="A focus session"><br><sub>A deep work block</sub></td>
    <td align="center"><img src="docs/images/focus-tracker.jpg" width="200" alt="The nudge tracker"><br><sub>Time tracker and nudge tracker</sub></td>
    <td align="center"><img src="docs/images/settings-nudges.jpg" width="200" alt="Nudge settings"><br><sub>Your apps, stop screen and goals</sub></td>
    <td align="center"><img src="docs/images/focus-notification.jpg" width="250" alt="Back to the forge notification"><br><sub>"Back to the forge."</sub></td>
  </tr>
</table>

- **Focus sessions** of 25, 45 or 90 minutes, with +5 to stretch one. The session sits in your notifications and on
  the lock screen while it runs.
- **Shield wall.** Leave Forge during a session and it nudges you back. The **nudge tracker** counts nudges, drifts,
  time away and how focused the session really was, with a timeline of what happened.
- **Time tracker**, in the spirit of Rize. It counts the time you spend in distracting apps (you choose which ones),
  per app and per device, and nudges you every few minutes you stay in them.
- **The pill and the stop screen.** A small pill drops over the distracting app with a line from Hercules. Stay too
  long (20 or 30 minutes, your call) and a full stop screen takes over until you hold to leave. The words change every
  time, and lean on the goals you write down, so they never turn into wallpaper.
- **Screen time from every device**: a tile per phone, tablet and PC, and app bars split by device.

## Gym log

A full workout tracker, built on Forge's own muscle map and drawings.

<table>
  <tr>
    <td align="center"><img src="docs/images/gym-explore.jpg" width="170" alt="Exercises by muscle"><br><sub>Browse by muscle</sub></td>
    <td align="center"><img src="docs/images/gym-exercise.jpg" width="170" alt="An exercise"><br><sub>Every exercise explained</sub></td>
    <td align="center"><img src="docs/images/gym-active.jpg" width="170" alt="A workout"><br><sub>Supersets, RPE, rest</sub></td>
    <td align="center"><img src="docs/images/gym-plates.jpg" width="170" alt="Plate calculator"><br><sub>Plate calculator</sub></td>
    <td align="center"><img src="docs/images/gym-finished.jpg" width="170" alt="Workout saved"><br><sub>Muscles worked</sub></td>
    <td align="center"><img src="docs/images/gym-progress.jpg" width="170" alt="Progress"><br><sub>Recovery and records</sub></td>
  </tr>
</table>

- **A big exercise library**, by muscle (chest, back, shoulders, arms, core, legs) or by equipment (barbell,
  dumbbell, machines, bands, kettlebells and more), with photos, step-by-step how-tos and the muscles each one hits.
- **Routines** like Full body, Push, Pull and Legs, ready to start, or make your own.
- **Logging that keeps up with you**: previous numbers beside each set, kg, reps and RPE, supersets, a rest timer that
  buzzes when it's over, and **set types** (warm-up, working, top set, back-off, drop set, to failure).
- **Plate calculator**: type the weight, pick your bar, and it shows the plates for each side.
- **After the workout**: time, volume and sets, a muscle map of what you worked, a picture to share, and XP for your
  Exercise labor.
- **Progress**: muscle recovery on the map (worked hard, recovering, ready), best lifts, history per exercise, and
  your body weight.
- **Form check** with [Rep grader](https://taranidhran1206-a11y.github.io/rep-grader/), inside Forge: *Check my form*
  on the Train tab, or the *Form check* chip on a squat, deadlift, bench press, overhead press, pull-up, push-up, curl
  or row in a workout. Record a set or pick a video and every rep is counted, measured and scored with a coaching
  overlay; the video never leaves your phone or browser. *Save to Forge* keeps the score and the first thing to fix
  in that exercise's note (this workout's note during a workout, otherwise the pinned one, so it shows next time),
  and on the phone the coached video saves to Movies/Forge.

## Fuel

A calorie and protein tracker in the style of Cal AI.

<table>
  <tr>
    <td align="center"><img src="docs/images/fuel-goal.jpg" width="200" alt="Set your goal"><br><sub>Your goal, worked out for you</sub></td>
    <td align="center"><img src="docs/images/fuel-result.jpg" width="200" alt="A meal estimated"><br><sub>A meal, broken down</sub></td>
    <td align="center"><img src="docs/images/fuel-day.jpg" width="200" alt="The day in Fuel"><br><sub>Your day and last 7 days</sub></td>
  </tr>
</table>

- **Snap** your plate, pick one **from the gallery**, **describe** it in words ("roti canai with dhal and teh tarik")
  or **scan** a barcode. Gemini works out what's on the plate and how many grams of each.
- **Numbers from a nutrition database.** For each item Forge looks the food up in
  [USDA FoodData Central](https://fdc.nal.usda.gov/) and uses its calories, protein, carbs, fat and fiber for those
  grams. Each item says where its numbers came from: **USDA**, **Open Food Facts** for barcodes, or **estimate** when
  the database has no close match (a local dish it doesn't know, say). A match that's far off from what's on the
  plate is thrown out rather than trusted.
- **Fix it in words** ("it was 2 eggs, no rice") and the estimate is redone. Change the portion before you log it.
- **Eat again** and **Quick add** for the meals you have all the time.
- **Goals from your numbers**: body, training days and aim (lose fat, maintain, build muscle) set calories, protein,
  carbs and fat, and you can change any of them.
- **The day at a glance**: a ring for calories left, bars for each macro, meals by breakfast, lunch, dinner and snacks,
  and your last 7 days.

## Hercules: coach, verdict and physique

<table>
  <tr>
    <td align="center"><img src="docs/images/coach.jpg" width="200" alt="Coach"><br><sub>Ask Hercules anything</sub></td>
    <td align="center"><img src="docs/images/verdict.jpg" width="200" alt="Hercules' verdict"><br><sub>His verdict on your day</sub></td>
  </tr>
</table>

- **Coach, in a terminal.** A chat with Hercules, your performance coach, laid out like a shell: `hercules>` and
  `you>` lines, a rule for each day's session, `[day review]`-style shortcuts and a `$` prompt to ask. He's blunt and
  he knows your day: your labors, focus, what you've eaten against your goals and your last workout.
- **Hercules' verdict.** At the end of the day he scores it, says what went right and wrong, and gives you
  tomorrow's fixes. The score is worked out from your real numbers, so it's the same every time; he only writes the
  words around it.
- **Physique check.** Front, side and back photos over time, side by side, and Hercules' read on what's changing.
  The photos stay on your device; only an analysis sends two of them to Gemini.

## Rank, Reflect and Plan

<table>
  <tr>
    <td align="center"><img src="docs/images/rank.jpg" width="200" alt="Rank"><br><sub>Your rank, quests and badges</sub></td>
    <td align="center"><img src="docs/images/reflect.jpg" width="200" alt="Reflect"><br><sub>Daily reflection</sub></td>
    <td align="center"><img src="docs/images/plan.jpg" width="200" alt="Battle plan"><br><sub>Battle plan</sub></td>
  </tr>
</table>

- **Rank, like a game.** Ten ranks: Iron, Bronze, Silver, Gold, Platinum, Diamond, Titan, Mythic, Apex and Legend
  (27,000 XP). Your badge glows in your rank's colour over a block XP bar, with your total, this week and your streak.
  **Daily quests** (clear your labors, reflect, focus, train, hit your protein), the **rank road** through all ten
  ranks, **nine badges** to unlock (First blood, Spark, Week warrior, Unbroken, Deep diver, Gym rat, Fuelled,
  Philosopher, Golden), your week as columns and where your XP came from. Quests and badges are read from what you
  already do, so XP still comes only from the things that always gave it.
- **Reflect.** A daily reflection: one prompt ("What skill did you sharpen?"), a few honest lines, and Hercules'
  insight on what you wrote. Forge reminds you at the time you choose (21:30 unless you change it), skips the
  reminder once you've written today's, and the reminder opens straight on Reflect.
- **Plan.** Your battle plan and weekly rules, in a terminal-style card. Type a directive, or a command: `status`,
  `rules`, `add <task>`, `help`.

## Wake-up challenge

Alarms you can only switch off by doing something. The alarm shows over the lock screen and won't stop until the
mission's done:

- **Push-ups** or **squats**, counted by the front camera, which watches your joints so half reps don't count
- **Steps**, **scan a code** you saved (say, on the bathroom mirror), **type** a line, a **memory** game or **sums**

It can snooze if you allow it, reminds you when it's time for bed, and checks a little later that you're really
awake. Finished push-up alarms count toward Hercules' verdict.

## Widgets, lock screen and updates

<table>
  <tr>
    <td align="center"><img src="docs/images/widgets.jpg" width="260" alt="Forge's widgets"><br><sub>The four widgets</sub></td>
    <td align="center"><img src="docs/images/lockscreen-plan.jpg" width="200" alt="Today's plan on the lock screen"><br><sub>Today's plan on the lock screen</sub></td>
    <td align="center"><img src="docs/images/settings.jpg" width="200" alt="Settings"><br><sub>Everything in Settings</sub></td>
  </tr>
</table>

- **Home screen widgets**, each with the Forge axe:
  - **Today's plan**: `[x]` and `[ ]` labors you tick right on the widget, how far through the day you are, and
    your next calendar event or next labor.
  - **Focus timer**: start, pause and stop a session from the home screen, with the time counting down live.
  - **Fuel ring**: calories left as a ring, with protein, carbs and fat.
  - **Rank and streak**: your rank, level and XP bar, and your streak with the last seven days.
  - The older **streak** and **mood** widgets are still there.
- **Your calendar on the widget, if you want it**: Settings → Widgets → *Calendar on Today's plan* lets Forge read
  the calendars on your phone (Google Calendar included) to show the next event. It's off until you turn it on.
- **Today's plan on the lock screen**: how much of the day has gone and your next labors. On Android 16 it asks to be a
  Live Update (Samsung's Now Bar).
- **Forge updates itself.** When there's a new version it downloads it, checks it, and installs it over the old one
  with all your data kept.
- **Settings in one place**: tap the gear on Today for your account and devices, the time tracker and nudges,
  permissions, Fuel goals, the alarm, the coach key and updates.

## Every device, in sync

<table>
  <tr>
    <td align="center"><img src="docs/images/onboarding.jpg" width="200" alt="Welcome"><br><sub>A quick welcome tour</sub></td>
    <td align="center"><img src="docs/images/onboarding-sync.jpg" width="200" alt="Your Forge on every device"><br><sub>Sign in once, sync everywhere</sub></td>
  </tr>
</table>

- **Sign in with Google** and your labors, focus, workouts, meals, verdicts and screen time sync both ways between
  your phone, your tablet and the website, through Firebase. Progress photos stay on the device that took them.
- **The website** is Forge for the browser, with the same look as the app: Today, Focus, Coach, Rank, Reflect, Plan,
  the gym log, Fuel, the verdict and Physique. The alarm, the time tracker, app nudges and the lock screen card need
  Android, so they stay on the phone.

## Install

**On your phone or tablet**

1. Download the APK from the button at the top, or from
   [Releases](https://github.com/taranidhran1206-a11y/Forge-/releases).
2. Open it and allow installing from this source if Android asks.
   **Coming from 2.4.9 or older?** 2.5 is signed with a new key, so Android won't install it over the old app.
   Uninstall Forge first, install 2.5, and sign in with Google: your labors, XP, reflections, coach chat, workouts
   and meals come back. Settings, alarms, photos and widgets live on the phone, so set those up again.
3. The welcome tour walks you through signing in and the permissions: notifications, usage access for the time
   tracker, showing over other apps for the nudges, and the camera for push-up and squat alarms. Skip any you don't want.

After that, Forge updates itself. Needs Android 7.0 or newer.

**In your browser**

Open [the website](https://idyllic-buttercream-e7f30a.netlify.app). On a phone you can add it to your home screen,
and in Chrome on a computer you can install it as an app.

## Keys

Hercules, Fuel, the verdict, Physique and Reflect's insights use Google's Gemini, and Fuel's numbers come from USDA
FoodData Central. **No key is in this code, the website or the APK.** The website and the app send their requests
to two small proxies on the website (`netlify/functions/gemini.mjs` and `netlify/functions/food.mjs`), and the
proxies add the keys on the server.

To set the keys (once, and again if you ever change one):

1. Make a Gemini key at [Google AI Studio](https://aistudio.google.com/apikey), and a free FoodData Central key at
   [api.data.gov](https://api.data.gov/signup/).
2. In Netlify, open the site, go to **Site configuration → Environment variables**, and add `GEMINI_API_KEY` and
   `USDA_API_KEY` with your keys.
3. Redeploy the site (**Deploys → Trigger deploy**).

Without `USDA_API_KEY` the food lookup falls back to USDA's shared demo key, which only allows a few lookups an hour;
past that, Fuel shows Gemini's own estimates, marked *estimate*.

Anyone can also use their own key instead: Coach → API key on the website, or Settings → Coach API key in the app.
That key stays on their device.

## Version history

| Version | What changed |
|---|---|
| **2.5.1** | Form check: Rep grader inside the Gym, with results saved to the exercise's note |
| 2.5.0 | Coach as a terminal; a terminal touch on Today; Rank like a game, with quests and badges; a daily reflection reminder; Focus, Fuel and new Today and Rank widgets with the axe; Fuel's numbers from USDA FoodData Central |
| 2.4.10 | No key in the code any more: Gemini goes through Forge's own proxy |
| 2.4.9 | Settings in one place, and each device's screen time always on Focus |
| 2.4.8 | A welcome tour, and sign-in you can always find, on the phone and the website |
| 2.4.7 | Screen time per device: a tile for each device and bars split by device |
| 2.4.6 | The time tracker and the rest of your tracked data sync across devices |
| 2.4.5 | A sturdier nudge pill |
| 2.4.4 | Tarani's own muscle pictures and matching equipment art in the gym log |
| 2.4.3 | Today's shortcuts as two columns of tiles that light up when live |
| 2.4.2 | Forge updates itself; the Now Bar |
| 2.4.1 | Alarm sound and snooze, more missions, bedtime and the awake check |
| 2.4 | The gym log redesigned on Forge's own muscle map; Forge on the web, synced with the phone |
| 2.3 | The nudge pill and the stop screen over distracting apps |
| 2.2 | Gym log, Fuel, Hercules' verdict, physique check, wake-up challenge, Google sign-in and sync |
| 2.1 | Redesign that scales to phones and tablets; the nudge tracker; Today's plan on the lock screen; Hercules |
| 2.0 | Forge rebuilt as a native Kotlin app, with widgets, tasks and the rank ladder |
| 1.x | The first Forge: a web app in a WebView with the coach, labors and ranks |

## Under the hood

| Part | How it's built |
|---|---|
| Android app (`android/`) | Kotlin, Room for local data, WorkManager, CameraX and ML Kit pose detection, Android 7.0 (API 24) and up, targets API 34, package `com.forge.app` |
| Website (`index.html`, `web/`) | Plain HTML, CSS and JavaScript modules, no build step. `classic/` is the old site, kept as it was |
| Sync | Firebase Auth (Google) and Firestore, `users/{uid}/{table}/{doc}`, the same format on the phone and the web |
| AI | Gemini Flash, falling back to other Flash models when one is busy, through `netlify/functions/gemini.mjs` |
| Nutrition data | USDA FoodData Central (FNDDS, SR Legacy and Foundation foods) through `netlify/functions/food.mjs`; Open Food Facts for barcodes |
| Exercise data | Free Exercise DB (public domain) and ExerciseDB names, see `web/data/exercises-licence.txt` |
| Hosting | Netlify deploys the website and the proxy on every push to `main` |
| Builds | GitHub Actions builds and tests the APK on every push. A smoke test drives it on an Android emulator and saves a screenshot of each screen (most pictures here come from those runs). Releases are signed with Forge's own key outside GitHub, so every version installs over the last |

---

<p align="center"><sub>Forge · built by Tarani</sub></p>
