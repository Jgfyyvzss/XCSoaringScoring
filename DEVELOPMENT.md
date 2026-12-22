# Development notes

Narrative context that doesn't fit CLAUDE.md's terse gotcha list - background,
open decisions, and a roadmap. Update this alongside CLAUDE.md when something
here gets resolved or superseded.

## Origin

Built as a native Kotlin/Compose reimplementation of the idea behind
[xcomps](https://github.com/DanielDe8/xcomps) (a Capacitor/Svelte app doing the
same job for SoaringSpot/GlideAndSeek), targeting SoaringScoring's own Public
API instead. Chose native Kotlin over Capacitor because the whole app is
"HTTP → JSON → SAF file write," which doesn't benefit from a web-view layer,
and scoped-storage file access maps more directly onto Kotlin/SAF APIs than
through a Capacitor plugin bridge.

## Distribution model & the API key tension

The SoaringScoring team issues **one API key to the app**, not one per user -
most of this app's users never need to touch an API key at all. That key is
baked in via `local.properties` → `BuildConfig.SS_API_KEY` at build time, and
is deliberately never committed to git.

That key originally only had `tasks:read`, so flight uploads needed a
separate personal `flights:write` key entered in Settings. SoaringScoring has
since merged both scopes onto the one existing key - confirmed live on
2026-09-05 (a test upload returned `NO_OFFICIAL_TASK`, a legitimate
downstream error, not an auth failure). Uploads now default to the same
effective key as everything else (`AppViewModel.confirmUpload()`:
`state.uploadApiKey.ifBlank { state.apiKey }`). The "Upload API key" Settings
field is an optional personal override, not a required separate credential -
and per the DustDevil sign-in decisions below, it (and the general "API key
override" field) are earmarked for full retirement once sign-in has been
tested for real, before release. Not removed yet - keep them as the fallback
until then.

This creates a real tension with F-Droid distribution: F-Droid builds strictly
from public source with no access to private secrets, so an F-Droid-built copy
would always compile with an empty key, and every F-Droid user would need to
supply their own personal key via Settings' override field - undermining the
"just works" experience that GitHub-distributed builds get. Two ways to
resolve this if F-Droid distribution becomes a priority:

1. Accept it - F-Droid users self-serve a key via the existing override.
2. Build a small server-side proxy that holds the key, so *no* distributed
   copy (GitHub or F-Droid) ever needs to contain it. Bigger lift, cleanly
   solves the problem.

Not yet decided. Dependency-wise, the app is otherwise a clean F-Droid fit -
no ads, no trackers, no Google Play Services, every dependency is Apache 2.0
(AndroxX, OkHttp, kotlinx.serialization).

## Feature history (roughly chronological)

- **Task download** - fetch a contest's tasks, download the XCSoar `.tsk` for
  a selected task, write to the correct XCSoar folder(s) under two names:
  `soaringscoring_task.tsk` (the stable name loaded by hand on day one) and
  `default.tsk` (the name XCSoar auto-loads on startup, so later comp days
  only need the download, no manual load).
- **Multi-folder support** - tick XCSoar and/or XCSoar Jet; writes go to every
  ticked folder. Nothing is ticked by default (opt-in, not opt-out), and the
  tick state persists across app restarts via `SettingsRepository` (keyed by
  folder URI).
- **Contest categorization & drill-down** - Current/Future/Past tabs
  (`ContestGrouping.categorize`), month-grouped lists matching SoaringScoring's
  own site, card-based UI, class-selection chips, timeframe-aware task
  filtering (Current shows only today's/most-recent task; Future/Past show
  everything for the selected class).
- **Waypoint download** - one action per contest (not per task, since the
  turnpoint set doesn't change day to day), writes to the `waypoints`/
  `Waypoints` subfolder (falls back to root on older XCSoar versions with no
  such folder) under the file's original server-supplied name (read from
  `Content-Disposition`, falling back to the download URL's last path
  segment, then to `soaringscoring_waypoint.cup` if neither is usable).
- **In-app help** - a minimal "Getting started" dialog behind the help icon
  in Settings' top bar (`HelpDialog` in `SettingsScreen.kt`), covering
  first-run setup and where files land in plain generic terms. Deliberately
  brief and content-light since it's expected to need rewording as real
  usage surfaces gaps.
- **IGC flight upload (v1, manual)** - separate top-level screen (not folded
  into the contest drill-down, since a pilot's entry address has no
  discoverable link to a specific contest via the API). Defaults to the same
  API key as everything else (see "the API key tension" above); only needs
  the pilot's `{competitionNumber}-{contestKey}` entry address entered once
  in Settings, with an optional personal key override for testing. Browses
  `.igc` files from the `logs`/`Logs` subfolder across every selected XCSoar
  folder, confirms before sending, shows a dedicated result dialog (not a
  snackbar) given the real stakes of a flight-scoring upload.
  **Being replaced by DustDevil.cloud sign-in - see below, actively in
  progress on the `OAuth` branch** - this manual version was always
  understood as a stopgap; keep it working as the fallback in the meantime
  (see the sign-in section for why it can't fully disappear even after
  sign-in ships).
- **Task alternates + quick official-task check** (built on the
  `TaskAlternates` branch, from `main`, independent of `OAuth`) - see
  `docs/FEATURE-check-updated-task.md` for the full design. Drill-down
  downloads now grab every candidate task for a day/class(/handicap), not
  just one - SoaringScoring publishes alternates before a task is made
  official, potentially with none yet flagged - saving each under a
  filename built by `AppViewModel.taskFileName()` and only writing the
  official one (if any) to `default.tsk`. **That filename always carries a
  taskId stub as a temporary workaround (2026-09-08)** - SoaringScoring's
  tasks endpoint returns the same `displayLabel` for every alternate on a
  day, with no other way to tell task A from task B; raised with the SS
  dev, revert to trusting the server's filename outright once fixed
  upstream (see CLAUDE.md gotcha 15a). A "Check for updated task" card on
  the contest list
  resolves the current official task with a single lightweight metadata
  call, reusing an already-downloaded alternate's bytes with **no network
  file transfer** when possible - matters most exactly when connectivity is
  worst (out at the launch vs. at the pilot briefing) - falling back to a
  fresh download only for a genuinely new task. `TaskListScreen` now renders
  one card per day/class/handicap slot (grouping several candidate rows),
  not one per task row. A **"Download Official and Alternate tasks" toggle**
  on the contest list (2026-09-08, set-before-use-and-retain by design - see
  `docs/FEATURE-check-updated-task.md`) lets a pilot narrow drill-down
  downloads to just the official task; flipping it always clears the stored
  Check record rather than risk it going stale.
- **Browse for a folder of .igc files (2026-09-09, `Develop` branch)** - a
  folder-open icon in the Upload Flight screen's top bar (`onBrowseFolder` in
  `UploadScreen`), for flight logs that didn't land in an XCSoar folder (e.g.
  Downloads, a synced folder). Deliberately scoped as part of the upload
  process, not a separate feature: it's a one-off alternative source for the
  same list, confirm dialog, and upload path already there, not a parallel
  UI or data model. Picks a folder via `ActivityResultContracts.OpenDocumentTree()`
  (same contract as the media-folder picker in Settings) and hands it to
  `AppViewModel.browseIgcFolder()`, which replaces `igcFiles` with whatever
  `XcsoarFolderStore.findIgcFiles()` finds there - reusing that function
  as-is, since its logs-subfolder-or-root fallback (written for XCSoar's own
  layout) already does the right thing for a plain folder of files. No new
  permission is persisted (`takePersistableUriPermission()` is deliberately
  not called) since this is a browse-once-for-this-visit action; leaving and
  re-entering the screen re-runs the normal ticked-folder scan via its
  existing `LaunchedEffect`, so the browsed view never needs explicit reset
  logic.
- **Home screen decluttering: Settings reorg + status line + Check card
  "Open"/"Clear" (2026-09-10, `Develop` branch)** - implements Part 2 of
  `docs/FEATURE-my-event-and-layout.md`, with the placement details below
  superseding what that doc originally proposed (see its status note). Both
  `DownloadAllAlternatesToggle` and `TargetFolderCheckboxes` moved from
  `ContestListScreen` into `SettingsScreen` (order: Download Alternates,
  Save to, Android/media access, Sign in with DustDevil/SoaringScoring -
  everything else already in Settings is unchanged). The home screen gained
  a single tappable `DownloadStatusLine` in their place - always navigates
  to Settings on tap, in every state: `"Saving Official & Alt to xcsoar &
  xcsoar_jet"` when ready, or an action ("Grant media access" / "Select
  file destination", in `colorScheme.error` with a trailing Settings icon)
  when it isn't.

  Separately, the existing `LastDownloadedTaskCheckCard` gained two actions
  addressing a real gap: the pre-existing "Check for updated task" only
  ever re-checks the *same* stored `dayId` - it has no way to get a pilot
  from "downloaded Day 1" to "viewing Day 2." **"Open"** (`AppViewModel.
  openLastDownloadedGroup()`) re-fetches the real `Contest`/`ContestClass`
  for the stored `contestId`/`classId` and navigates into the task list -
  deliberately ignoring the stored `dayId`, since `TaskListScreen`'s own
  date-driven filtering already shows whatever day is actually current once
  there. Takes a completion callback rather than being fire-and-forget like
  every other selection function here, specifically because MainActivity's
  `composable("tasks")` renders nothing at all when `selectedContest` is
  null - navigating before the contest resolves would be a dead-end blank
  screen, so the callback only fires once it's confirmed to exist (a
  missing *class* still resolves and navigates, same as normal browsing
  before picking one; only a missing *contest* is treated as a failure,
  surfaced via the pre-existing `statusMessage` snackbar, now also wired up
  on `ContestListScreen` since this is the first thing on the home screen
  that needs it). **"Clear"** (`AppViewModel.clearLastDownloadedGroup()`) is
  the same underlying record the Alternates toggle already clears
  automatically, just exposed as an explicit pilot action for "done with
  this event."

  This was deliberately chosen over building "My Event" (Part 1) itself -
  see the roadmap entry above for why - as a cheaper way to test whether
  the daily re-entry friction is actually solved before committing to the
  bigger mechanism.
- **First-run help dialog (2026-09-10, `Develop` branch)** - full spec in
  `docs/FEATURE-first-run-help.md`, prompted by a real tester getting stuck
  on the Android system folder picker's easy-to-miss "USE THIS FOLDER"
  confirm button, not a hypothetical gap. Shows automatically once, on
  first launch only (`SettingsRepository.hasSeenFirstRunHelp`, defaults
  `false` so a genuinely fresh install shows it, never reset once true) -
  triggered from `ContestListScreen` since that's the first screen a pilot
  sees, deliberately not waiting on contest data or folder permissions
  since the content depends on neither. Reuses the **exact same**
  `HelpDialog` composable as the pre-existing manual Settings help icon
  (dropped `private` so `ContestListScreen` can call it too, matching how
  `MediaFolderAccessSetting`/`TargetFolderCheckboxes` already share across
  screen files) rather than forking a second copy of the content - one
  list to keep current, not two that could drift apart. The one behavioral difference
  between the two triggers is deliberate: `HelpDialog` gained a `blocking`
  parameter (`false` by default, preserving the manual trigger's existing
  tap-outside-to-dismiss behavior unchanged, per the spec's explicit
  "don't touch the manual trigger" scope) - the automatic first-run showing
  passes `blocking = true`, disabling both tap-outside and back-press
  dismissal via `DialogProperties`, per the spec's "dismissed only via an
  explicit button" requirement.

  Content changes beyond the trigger: the Android/media step is now split
  into two bullets, with the specific confirm-button phrase bold via
  `buildAnnotatedString`/`SpanStyle` - previously this whole step was one
  generic line that never actually named the confirm-button trap, which is
  the entire reason this feature exists. The waypoint-download and
  IGC-upload bullets, which already referenced "the pin icon" / "the
  document upload icon" in words, now render that real icon
  (`Icons.Filled.Place` / `Icons.Filled.UploadFile` - matching what's
  actually on screen on `TaskListScreen`/`ContestListScreen`) next to the
  text instead of only describing it - deliberately not attempted for
  Android's own system-UI confirm button, since there's no in-app icon to
  reuse there and inventing one risks mismatching what a given device
  actually shows.
- **`.cup`/`.xctsk` task export (`AllTaskFormats` branch)** - full spec in
  `docs/FEATURE-cup-xctsk-export.md`. Every `TaskRow` already carries
  sibling URLs for SeeYou `.cup` and XCTrack/Oudie N `.xctsk`, resolved
  server-side per-`taskId` same as the existing `.tsk` - confirmed via the
  SoaringScoring dev's own endpoint docs, not assumed. Two independent
  Settings toggles (`saveCupEnabled`/`saveXctskEnabled`) write into one
  shared, pilot-chosen SAF folder (`exportFolderUri`, hinted at Downloads,
  fully browsable - `TaskExportSetting` in `FolderPicker.kt`), completely
  separate from the `Android/media` grant. Deliberately works on a device
  with **no XCSoar installed at all** - `downloadTaskGroup()`'s gate only
  blocks when neither an XCSoar folder nor export is configured; an
  export-only pilot skips the `.tsk`-to-XCSoar step entirely (and
  correspondingly never populates `LastDownloadedTaskGroup`/the Check
  card - nothing on XCSoar's disk to check against, which is expected, not
  a bug). New `storage/ExportFolderStore.kt` handles the actual write,
  deliberately kept separate from `XcsoarFolderStore` (no `tasks`/`waypoints`
  subfolder logic applies to an arbitrary export folder). Filenames reuse
  `taskFileName()` unmodified - it already works generically off whatever
  extension the server returns.

  Rolled into the same change: the `default.tsk` reliability fix (see
  CLAUDE.md gotcha 4) - `XcsoarFolderStore.resolveTargetFile()`'s fallback
  lookup switched from `DocumentFile.findFile()` (known to silently miss
  existing documents on some devices/providers) to the same
  `listFiles()`-based manual match already used reliably elsewhere in that
  file, fixing `default.tsk` occasionally becoming `default(1).tsk` across
  app restarts. `ExportFolderStore` uses the corrected pattern from the
  start.

## DustDevil.cloud sign-in (in progress - `OAuth` branch)

**Status: design settled, client-side scaffolding being built now, blocked
on the SoaringScoring dev for the pieces only they can provide** (redirect
URI approval + `client_key_id`; scope confirmation). This replaces IGC
upload's manual key/address entry (above) with a real sign-in flow. Read
`docs/DustDevil_OAuth_reference.md` (the reference doc supplied by the
SoaringScoring dev, kept verbatim in this repo - source of truth) for the
full protocol before touching this code - what follows is the design as
agreed, not a substitute for that doc.

**Context**: DustDevil.cloud is the pilot-facing side of the SoaringScoring
platform (event discovery, entry, payment) - a separate surface from the
Public API this app otherwise talks to.

**Why this is a better fit than generic OAuth**: DustDevil's OAuth server
doesn't support PKCE, so a native app can't run the standard authorization
code flow directly against it. Instead, SoaringScoring proxies the whole
exchange through their own already-registered OAuth client - our app never
talks to DustDevil directly, only to SoaringScoring's own API. This is
meaningfully less work on our side than implementing `AppAuth`/PKCE ourselves
against DustDevil.

**The two insights that shape the design**:

1. The exchange response hands back a pilot's contest entries with `localPart`
   **ready to use** directly with the Task Distribution and Flight Upload
   APIs - "no need to ask the pilot for it." This eliminates the
   hand-typed-entry-address problem entirely, not just the key problem.
2. The exchange call itself authenticates with **our app's own key**
   (`Authorization: Bearer ssk_live_...`), not a pilot-specific secret. Since
   `flights:write` is now confirmed live on our existing app-wide key (see
   "the API key tension" above - tested 2026-09-05), uploads work exactly
   like task/waypoint downloads already do: one shared key baked into the
   app, with pilot *identity* established by sign-in rather than by a
   personal secret.

**Decisions locked in** (2026-09-05):

- **Personal API keys are being retired, not just made optional** - both the
  general "API key override" and "Upload API key override" Settings fields.
  Timing: **after DustDevil sign-in has been tested for real, before
  release** - not now. They stay as the working fallback/testing path until
  then; don't remove them as part of this branch's scaffolding.
- **Sign-in is restricted to the app's built-in key only.** The
  `client_key_id` used to start the flow and the key used to redeem the code
  at exchange must be the *exact same key* - the reference doc is explicit
  that a code redeemed by a different key than the one that started the flow
  fails identically to an expired/reused code (a plain 404, no way to tell
  them apart). Since a personal override can differ from the built-in key,
  "Sign in with SoaringScoring" is hidden/disabled whenever a personal
  override is set, and the exchange call always uses `BuildConfig.SS_API_KEY`
  directly - never `state.apiKey`/`state.uploadApiKey`, which can carry an
  override.
- **Redirect scheme: `xcsoaringscoring://oauth-callback`.** Considered a
  reverse-domain scheme instead (e.g. `com.soaringscoring.taskloader.oauth`),
  which is the RFC 8252-style native-app-OAuth convention specifically
  because it's collision-resistant against other apps' custom schemes
  (Android doesn't enforce scheme uniqueness). Rejected that option here for
  two reasons: (1) it would have baked in `com.soaringscoring.taskloader`,
  the applicationId *at the time* - which was indeed renamed shortly after
  (2026-09-05, to `com.soaringscoring.xcsoaringscoring` - see "Project/display
  name" below), and again later (2026-09-08, to
  `io.github.jgfyyvzss.xcsoaringscoring` - see the same section) precisely as
  anticipated, validating the decision to decouple the two; a reverse-domain
  scheme would have needed re-registering with the dev at each of those
  points, this one didn't; (2) a reverse-domain scheme is meant to signal a
  domain *you* control, but our applicationId was, at the time, already
  borrowed from SoaringScoring's own name rather than a domain we own, so the
  collision-resistance argument didn't carry the usual weight and a
  domain-shaped string would have arguably misrepresented ownership we didn't
  have (the 2026-09-08 rename to `io.github.jgfyyvzss.*` has since resolved
  that specific concern, but by then it no longer mattered for this
  decision). `xcsoaringscoring://oauth-callback` tracks the new product
  name instead, is decoupled from whatever the applicationId ends up being,
  and the collision risk in practice is low for a scheme this specific to a
  niche gliding-competition app. On the custom-scheme interception risk that
  motivates PKCE in general: real but low-severity here specifically because
  redeeming the code requires our app's *secret* key, which an intercepting
  app wouldn't have - worst case is a denied/dropped sign-in attempt
  (denial-of-service), not a credential or identity leak.
- **`MainActivity` needs `android:launchMode="singleTask"` plus an
  `onNewIntent()` override** to receive the redirect without spinning up a
  second Activity instance and losing in-memory `AppViewModel` state (ticked
  folders, selected contest, etc.) mid-flow.
- **Bespoke error handling, not the existing `describeError()` pattern.**
  The DustDevil endpoints' error table is bare HTTP status codes with
  different meanings at different steps (400 only at the start redirect,
  401/403/404 only at exchange) - not the `{code, message}` JSON envelope
  the rest of the API uses. Needs its own interpreter keyed on `httpCode`,
  not `code`.
- **UX cases to handle explicitly**: the pilot backing out of the Custom Tab
  without completing sign-in (no redirect ever arrives - needs a
  cancel/timeout affordance, not an indefinite spinner); the 400-at-start
  case (redirect URI not yet approved) needs its own distinct message; a
  "sign out / switch pilot" action once an entry is cached.

**Flow**:

1. One-time setup with the SoaringScoring dev (not code): confirm
   `contests:read` is already on our existing key (likely already true -
   `/contests` already works with it per the Gotchas list) or add it,
   register our app's `xcsoaringscoring://oauth-callback` redirect URI
   against that same key, get the key's public `client_key_id`.
2. "Sign in with SoaringScoring" button in Settings, shown only when no
   personal key override is set; replaces the manual entry-address field
   once tested (kept as fallback until then per the retirement timing above).
3. Opens a **Chrome Custom Tab** (not a WebView - login credentials should
   never pass through a view our app code could inspect) at
   `/api/auth/dustdevil/mobile-start?client_key_id=...`.
4. A manifest intent-filter on `xcsoaringscoring://oauth-callback` catches
   the redirect with the short-lived (2 minute), single-use code.
5. Redeem immediately - POST to `/auth/dustdevil-mobile/exchange` using
   `BuildConfig.SS_API_KEY` specifically. Must happen right away; the doc is
   explicit the code expires fast and can't be redeemed by a different key
   than the one that started the flow.
6. Store the result (pilot name/email + full entries list: contest, class,
   competition number, `localPart`) in DataStore. Upload flow becomes: signed
   in? → pick an entry from the list (or remember the last one) → upload
   using the app's key + that entry's `localPart`.
7. **Keep the manual address field as a fallback**, not a full replacement -
   the doc notes a contest DustDevil knows about but hasn't synced to
   SoaringScoring yet just won't appear in the entries list ("not an error"),
   so there's a real scenario where sign-in won't surface an entry a pilot
   actually needs.

**Still pending from the SoaringScoring dev before this can be tested
end-to-end**:

1. Confirmation that `contests:read` is (or can be) on our existing key.
2. The redirect URI (`xcsoaringscoring://oauth-callback`) registered and
   approved against that key.
3. That key's public `client_key_id`.

Until those land, `mobile-start` 400s immediately (per the doc, "rather than
starting a sign-in that could never complete") - so the client-side
scaffolding on this branch is built and ready, but the sign-in button stays
disabled with an explanatory message until a real `client_key_id` is
configured (mirrors the existing `BuildConfig.SS_API_KEY`-missing fallback
pattern).

### Design note: OAuth-aware task browsing shortcut (proposed, not yet built)

Prompted by SoaringScoring's fuller "Finding your task" pilot guide, which
describes DustDevil.cloud's own site behavior: "Signing in... lets the site
redirect you straight to your pilot page for the active contest, skipping
the competition and class browsing steps." Worth doing the equivalent here,
since the data to do it already exists in code - `DustDevilEntry` already
carries `contestId`/`classId` per entry, fetched for the upload flow. This
is a genuinely separate capability from the upload-identity use above, not
implied by it - flagging it as its own unbuilt proposal rather than folding
it silently into "decisions locked in."

**What's resolved for free**: contest + class. No new API surface - this is
literally the same `DustDevilEntry` data already sitting in `AppUiState`
once signed in.

**What's NOT resolved - question for the SoaringScoring dev**: handicap. On
a DHT day each glider flies a different total distance, and per the guide
"the site automatically shows your handicap-specific file" - but that's
DustDevil.cloud's own site presumably reading the pilot's registered glider
handicap from *their* records. Nothing in the exchange response
(`docs/DustDevil_OAuth_reference.md`) carries a handicap or glider field, so
our app has no way to auto-resolve it today. **Ask: is a pilot's glider /
handicap value available through any endpoint (the exchange, or a separate
one)?** If yes, this shortcut can resolve event + class + handicap
completely, matching the site's behavior exactly. If no, it resolves event +
class only, and a DHT day still needs the same manual pick-your-handicap
interaction as today (the multi-alternate task group from
`FEATURE-check-updated-task.md`'s grouping).

**Ambiguity the guide's phrasing glosses over**: `entries` is a list, and
`docs/DustDevil_OAuth_reference.md` doesn't say it's filtered to "only the
currently active contest" - a pilot with entries in more than one imported
contest makes "the pilot's specific current event" ambiguous from sign-in
data alone. No new UI needed for this though - it's the same shape as
Upload's existing multi-entry case, so reuse `DustDevilEntryPicker` (or the
same underlying pattern) rather than building a second picker.

**Proposed shape**: not a conditional start destination (branching what the
app opens to adds real complexity for a should-always-work app) - instead an
additional action on `ContestListScreen` (something like "Jump to my
event"), visible only when signed in with a resolvable entry, that:
1. Resolves the entry (auto if one, picker if more than one).
2. Fetches the *real* `Contest`/`ContestClass` objects from
   `getContests()`/`getClasses()` matching that `contestId`/`classId` -
   **not** a synthetic object built from just the entry's
   `contestId`/`contestName`. This matters concretely:
   `ContestGrouping.categorize()` needs real `startDate`/`endDate`/
   `timezone` to correctly classify Current vs. not, and the entry doesn't
   carry those.
3. Navigates straight into `TaskListScreen` with that class pre-selected -
   the existing date-based "today's task" filtering in `TaskFiltering`/
   `ContestGrouping` already does the rest, entirely unrelated to sign-in.

The full browse-everything flow stays completely untouched and
simultaneously available either way - same philosophy as every other
DustDevil integration point so far: it offers a shortcut, it never removes
the manual path.

## Known incidents worth remembering

- **Case-sensitive folder names caused silent data loss.** One XCSoar install
  used `Tasks`, another used `tasks`; the app's exact-case lookup only ever
  matched one of them, so overwrites silently succeeded on one device while
  the other quietly accumulated duplicate `Tasks (1)`, `Tasks (2)` ... folders
  that XCSoar never read from. Root-caused by testing on two real devices with
  two different XCSoar versions - not something reproducible from a single
  test device. Take device-specific folder/file behavior seriously; don't
  assume one confirmed-working device generalizes.
- **A scoped update once shipped without all its dependent files.** The
  waypoint "get waypoints" button was added across three files in one update;
  a follow-up fix touched two *different* files. If a branch was created from
  a point in history before the first update merged, applying just the second
  update's files left the UI referencing state the ViewModel didn't have
  wired up (or vice versa). Lesson: when re-applying a partial update onto an
  uncertain branch state, prefer re-shipping the *complete* set of files a
  feature touches, not just the newest diff.
- **A doc-only commit reverted unrelated doc updates because it was based on
  a stale copy.** A separate session wrote the DustDevil sign-in proposal
  into `CLAUDE.md`/`DEVELOPMENT.md` (commit `c0abcda`) from a version of
  those files that predated another session's same-day updates (merged
  API key behavior, the in-app help dialog shipping, waypoint/task filename
  changes) - so that commit silently dropped all of it even though the
  underlying *code* for those features was intact and committed separately.
  Neither session did anything wrong in isolation; the failure mode is
  editing shared markdown files without re-reading the current on-disk
  state immediately before writing. Re-read `CLAUDE.md`/`DEVELOPMENT.md`
  fresh before any edit that isn't a small, obviously-isolated addition.
- **A zip overlay once nested the project inside itself** (`SSTaskLoader/`
  containing another `SSTaskLoader/`), because extracting a zip whose root
  folder matches the destination folder's name merges incorrectly by default
  in some extraction tools. Silently caused Android Studio to keep building a
  stale copy for a while. When overlaying a scoped update: drag the *contents*
  of the top-level folder when it should merge into an existing folder, or
  drag the folder *itself* when its contents are meant to land at a new,
  correctly-named path one level down (e.g. a package folder like `app/`
  landing on top of an existing `app/`). Getting this backwards is the
  single most common failure mode in this project's update process.

## Release process

1. Bump `versionCode` (+1, never reuse) and `versionName` in
   `app/build.gradle.kts` (skip both for a genuine first release).
2. Build → Generate Signed Bundle/APK → release variant. Output filename is
   auto-versioned (`XCSoaringScoring-<versionName>-release.apk`) via a Gradle
   `applicationVariants.all` hook.
3. GitHub → Releases → Draft a new release → tag `vX.Y.Z` against `main` →
   attach the signed APK → publish.
4. Large/risky changes go through a feature branch + PR review before landing
   on `main`, not straight commits - see branching workflow discussed in
   project history if this needs re-explaining to a new contributor.

## Open items / roadmap

- **DustDevil.cloud sign-in** - see the dedicated section above. Client-side
  scaffolding in progress on the `OAuth` branch (Custom Tab launch, redirect
  handling, DustDevil API models, DataStore session storage). Blocked on the
  SoaringScoring dev for redirect URI approval + `client_key_id` before it
  can be tested end-to-end; the sign-in button stays disabled until then.
- **OAuth-aware task browsing shortcut ("My Event") - held (2026-09-10),
  not rejected.** Full spec in `docs/FEATURE-my-event-and-layout.md` (Part
  1); see "Design note" under the DustDevil section above for the original
  reasoning. Still blocked on asking the SoaringScoring dev whether a
  pilot's glider/handicap is available anywhere (determines whether this
  could resolve handicap too, or just event + class), but that's no longer
  the reason it's on hold - see below for what shipped instead and why this
  is waiting to see if that's enough first.
- **"My Contests" filter/highlight - the anticipated trigger arrived; a
  different fix shipped instead of this one.** The deferred note below (from
  2026-09-09) said to revisit once the Current list looked likely to get
  long - that happened almost immediately, from real user feedback (not
  hypothetical), prompting `docs/FEATURE-my-event-and-layout.md`. But the
  conclusion wasn't "build the badge": discussion (2026-09-10) judged a
  same-contest-list filter/badge still didn't go far enough to address the
  underlying friction (finding *and re-entering* your own contest, not just
  spotting it in a list), while a full "My Event" shortcut was more building
  than was justified before knowing whether a cheaper fix would do. That
  cheaper fix - extending the existing Check card with "Open" and "Clear" -
  is what actually shipped; see the new feature-history entry below. Original
  deferred reasoning, for the record: not because contest selection is a
  one-off (the app doesn't persist a selected contest across restarts, so a
  pilot re-drills-down Current → contest → class every time they reopen the
  app - daily, through a comp), but because that recurring pick was still
  fast enough while the Current list stayed short.
- **Geographic contest filter (e.g. a Settings-level region filter) -
  considered (2026-09-10), dropped.** Raised as another way to shrink a
  growing Current list. `Contest` has no location field at all (`id`,
  `slug`, `name`, `organisationName`, `startDate`, `endDate`, `timezone` -
  see `api/Models.kt`); `timezone` could serve as a rough zero-new-API-surface
  proxy (bucket by IANA continent prefix), but it's optional and already
  flagged as unreliable (CLAUDE.md gotcha 7), and the dev's own instinct was
  that a single-region bucket wouldn't help pilots in contest-dense regions
  (Europe named specifically). More fundamentally, it solves a different
  problem than the recurring friction driving this discussion - it helps
  someone *discovering* a contest to enter, not someone *returning* to the
  one they're already in. Not planned.
- **Personal API key retirement** - both Settings override fields (general
  and upload) are earmarked for removal once DustDevil sign-in has been
  tested for real, before release. Not done yet - see "Decisions locked in"
  above.
- **Remove the taskId filename stub once SoaringScoring fixes task
  labeling** - see the "Task alternates" feature history entry and CLAUDE.md
  gotcha 15a. Currently every saved task file gets `_<taskId stub>` appended
  because the tasks endpoint returns an identical `displayLabel` for every
  alternate on a day; raised with the SS dev, blocked on their fix, not
  something to resolve client-side.
- **F-Droid submission** - blocked on the API-key distribution decision
  above, plus the usual F-Droid prerequisites (LICENSE file, committed
  Gradle wrapper, `fdroiddata` metadata PR).
- **Custom launcher icon** - currently a hand-drawn top-down glider silhouette
  vector (banked, gull-wing style), replaceable via Android Studio's Vector
  Asset tool or by generating new VectorDrawable XML directly.
- ~~**Project/display name**~~ - **Done (2026-09-05).** Full rename from
  SS Task Loader/SSTaskLoader to XCSoaringScoring, matching the GitHub repo
  rename: Kotlin package + `namespace` + `applicationId`
  (`com.soaringscoring.taskloader` → `com.soaringscoring.xcsoaringscoring`),
  `app_name` string resource, Gradle root project name, `Theme.SSTaskLoader` →
  `Theme.XCSoaringScoring`, release APK filename prefix, and the
  `proguard-rules.pro` keep rule (easy to miss - it hardcodes the old
  package path and silently stops matching on a rename, which only bites on
  a minified release build). The applicationId change means any device with
  the old build installed needs a fresh install, not an in-place update -
  see CLAUDE.md gotcha 14. The DustDevil redirect scheme was deliberately
  chosen not to depend on this rename (see the sign-in section above) and
  needed no changes.
- ~~**applicationId no longer looks like an official SoaringScoring
  product**~~ - **Done (2026-09-08).** Second applicationId/namespace/Kotlin
  package rename: `com.soaringscoring.xcsoaringscoring` →
  `io.github.jgfyyvzss.xcsoaringscoring` - the `com.soaringscoring.*` prefix
  read as if this were an official product of theirs rather than an
  independent client of their public API. `io.github.<username>` is the
  standard reverse-DNS fallback for apps without an owned domain. Same
  fresh-install/DataStore-loss caveat as the 2026-09-05 rename (see CLAUDE.md
  gotcha 15) and the same non-impact on the DustDevil redirect scheme. Files
  touched: every `.kt` file's `package`/import lines (moved directory:
  `app/src/main/java/com/soaringscoring/xcsoaringscoring/` →
  `app/src/main/java/io/github/jgfyyvzss/xcsoaringscoring/`), `app/build.gradle.kts`
  (`namespace`, `applicationId`), `app/proguard-rules.pro` keep rule, and the
  "Where things live" ASCII paths in CLAUDE.md/README.md (these use `/`, not
  `.`, so a dot-based find/replace misses them - caught this the hard way
  while doing this rename).
