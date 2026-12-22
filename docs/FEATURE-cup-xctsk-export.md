# Feature: `.cup` / `.xctsk` task export

## Why

Pilots want task files in formats other tools understand: SeeYou `.cup`
(viewable in WeGlide/SkySight) and `.xctsk` (XCTrack / SeeYou Navigator /
Oudie N), alongside the existing XCSoar `.tsk` download.

## API

Confirmed via the SoaringScoring dev's own endpoint docs - every `TaskRow`
already carries sibling URLs for all three formats:

```
GET /contests/:contestId/task-days/:dayId/seeyou-cup?taskId=...&handicap=...
GET /contests/:contestId/task-days/:dayId/xcsoar-tsk?taskId=...&handicap=...
GET /contests/:contestId/task-days/:dayId/xctsk?taskId=...&handicap=...
```

All three are resolved server-side per-`taskId` (and per-`handicap` on DHT
days) - `TaskRow.files.seeyouCup`/`.xcsoarTsk`/`.xctsk` already point at the
correct, task-specific file. No new query params needed client-side, same as
the existing `.tsk` handling.

**Don't confuse this with `downloadWaypoints()`'s existing `.cup` usage** -
that function already downloads `files.seeyouCup` too, but as the contest's
shared waypoint database (any task's `.cup` works for that, since the
waypoint rows are the same across the whole contest). This feature cares
about the *other* part of that same file - SeeYou's optional "Related Tasks"
section, which is genuinely task-specific (it's what the `?taskId=` param
actually resolves). The two uses don't conflict; `downloadWaypoints()` is
unchanged.

## Design

- **One shared export folder** for both `.cup` and `.xctsk`, not two
  separate grants. Independent SAF tree grant (`ACTION_OPEN_DOCUMENT_TREE`)
  from `Android/media` - persisted via `SettingsRepository.exportFolderUri`.
  Hinted at the Downloads folder when the picker opens (best-effort, via
  `EXTRA_INITIAL_URI` - some OEM pickers may ignore it), but fully
  browsable - the pilot can pick anywhere.
- **Two independent toggles** (`saveCupEnabled`/`saveXctskEnabled`), not one
  combined switch - a pilot might want only one format.
- **Works on a device with no XCSoar installed at all.** `downloadTaskGroup()`
  only hard-blocks when *nothing* is configured to receive anything
  (`selectedFolders.isEmpty() && !exportEnabled`) - an export-only pilot
  with zero ticked XCSoar folders but `.cup`/`.xctsk` export on on a chosen
  folder proceeds normally. Don't reintroduce a flat "XCSoar folder
  required" gate here.
- **Every variant gets exported**, not just the official task - matches
  `downloadAllAlternates`'s existing all-variants-by-default behavior.
- **Filenames reuse `taskFileName()` unmodified** - it just finds the last
  `.` in whatever filename the server returns and inserts the taskId stub
  before it (see CLAUDE.md gotcha 15a), so `.cup`/`.xctsk` exports get the
  same taskId-stub naming as their sibling `.tsk`, automatically.
- **`LastDownloadedTaskGroup`/"Check for updated task" stays XCSoar-only.**
  It doesn't apply to an export-only pilot - there's nothing on XCSoar's
  disk to check against, so the Check card simply won't appear, which is
  correct, not a gap.
- **The home screen's `DownloadStatusLine`** stays XCSoar-only too - doesn't
  describe export status. A pilot checks that in Settings instead.

## Also in this change: the `default.tsk` reliability fix

Not strictly part of this feature, but shipped in the same pass:
`XcsoarFolderStore.resolveTargetFile()` used `DocumentFile.findFile()` to
check whether `default.tsk` already existed before deciding whether to
create it - that API can silently miss existing documents on some
devices/providers (CLAUDE.md gotcha 4), and a miss here fell through to
`createFile()`, which auto-renames on an untold collision: `default(1).tsk`,
`default(2).tsk`, etc. Fixed by switching to the same `listFiles()`-based
manual match this file's own `resolveSubfolderOrRoot()` already used
reliably. `ExportFolderStore` (new, for this feature) uses the same corrected
pattern from the start.
