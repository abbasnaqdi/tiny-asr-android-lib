# Model Updates (Speeches & Translation)

The sample app can update **already-installed** speech (TinyASR) and translation (TinyTranslate) model
packs when newer versions are published. Downloading/verification/storage still belong to the app
(`DefaultModelRepository`); the library remains engine-only and never touches the network.

## How it works

1. **Update manifest** (`catalog/model-update-manifest.json`, embedded in this repo and fetched over HTTPS from
   `https://raw.githubusercontent.com/abbasnaqdi/tiny-asr-android-lib/main/catalog/model-update-manifest.json`):
   contains both catalog revisions and all 288 known assets (`41` speech assets incl. VAD/TinyLID/tinypar packs +
   `247` translation assets), each with stable id/file name, `gzSize`/`rawSize`, `sha256Gz`/`sha256Raw`, and the
   pinned download base URL.
2. **Check:** `DefaultModelRepository.checkModelUpdates()` fetches the manifest (timeout, HTTPS/localhost-only,
   max 2 MB, redirects validated), validates schema/epoch/hashes/file names/namespaces/completeness, applies the
   new descriptors to the in-memory store, persists the accepted manifest to
   `<filesDir>/models/model-update-manifest.json`, and compares **installed receipts** (`.meta` + raw file)
   against the new descriptors. Only installed assets whose SHA-256/size changed are reported; uninstalled assets
   are never downloaded by an update. Unchanged installed assets just get their receipt revision refreshed.
3. **Apply (crash-atomic batch transaction):** `DefaultModelRepository.applyModelUpdates(updates)` validates the
   whole plan against the accepted manifest version/asset descriptors and current receipts (stale plans, duplicate
   ids and deleted assets are rejected), holds a **directory-wide batch lock** so other repository instances can
   never load a mixed core/encoder/decoder set, writes a batch journal listing tracked file names, downloads each
   changed asset to a `.part` file (target-hash sidecar stamp prevents cross-hash resume), verifies gzip SHA-256 +
   CRC/size + raw size + raw SHA-256, and replaces raw+meta while keeping per-asset raw/meta backups. After all
   assets succeed the generation marker is bumped (`.model-generation`) and the journal is atomically renamed to a
   committed marker before backups are dropped. Any failure/cancellation restores **only assets this batch actually
   replaced** (`NonCancellable` rollback) and clears the journal; process death mid-batch is recovered at next
   startup: an active journal rolls every tracked asset back to the old set, while a committed marker finishes
   cleanup and keeps the new set. Old models stay usable offline throughout.
4. **Future downloads:** the saved manifest remains active across restarts, so models that were not installed yet
   are fetched at the latest manifest version/URL/hash when first used. A corrupt/incompatible saved manifest is
   ignored and the embedded catalogs are used instead.
5. **Invalidation:** `MainController` closes cached ASR/translator engines, recreates/prepares as needed and
   refreshes cache stats after updates. `VoiceImeController` checks `repository.modelGeneration()` before each
   session/translation and drops its warm ASR/translator engines when model files changed elsewhere.
6. **Automatic vs manual:**
   - Setting **Model updates → Automatic model updates** (default **on**, persisted): on app launch with at least
     one installed model and an **unmetered internet connection** (Android `ConnectivityManager`), the app checks
     and automatically applies available updates (progress visible in Settings → Model updates). Manual
     **Check & update models** always works, including on metered networks; while recording/transcribing/preparing
     the button is disabled with a localized hint, the switch is disabled during an active update, and
     Updated/Failed banners can be dismissed (Updated also auto-hides after 6 s).
   - Button **Check & update models** works regardless of the toggle: checks, applies available updates, and
     reports one of: checking, N updates found · size, updating N/M, all installed models up to date, N files
     updated, or a localized failure message.
   - `clearAll()` (confirmed by a dialog; transcript work is preserved, failures surface as localized errors)
     deletes models + saved update manifest, resets descriptors to embedded catalogs and bumps a storage epoch, so
     an in-flight download/install (including `installFromUrl`) cannot resurrect cleared files. `delete` does the
     same epoch bump for deleted assets.
   - **Background scheduling:** `ModelUpdateWorker` (WorkManager, unique periodic work every 24 h, constraints:
     unmetered network + charging + battery not low, exponential backoff) runs the same check/apply transaction via
     the pure `executeModelUpdate` runner and posts a notification (channel `tinyasr_model_updates`, progress +
     updated/failed; requires POST_NOTIFICATIONS on Android 13+). The app schedules it when automatic updates are on
     (cancels when off) and requests notification permission when enabling the switch.
   - **Stable/Beta channels:** Settings → Model updates → Update channel (persisted `stable`/`beta`); stable uses
     `catalog/model-update-manifest.json`, beta uses `catalog/model-update-manifest-beta.json` (both verified by
     `build_update_manifest.py --check`; anti-rollback stays global/monotonic across channel switches).
   - **Per-asset deletion:** Settings → Model storage lists installed speech/translation files with kind + size
     and a confirm dialog to delete one asset (repository bumps generation, closes/recreates warm engines, refreshes
     cache; transcript preserved). Missing files re-download on next use.
   - **Main/IME coordination:** `MainController` defers/guards updates while recording/transcribing/preparing,
     cancels jobs safely on Clear/dispose, recreates engines after updates, and retranslates existing results;
     long-lived keyboard repositories call `refreshModelMetadata()` and invalidate only the translator mid-session,
     closing the warm ASR engine at the next session boundary. Both repositories share in-process directory/asset
     locks and atomic store state snapshots; unique temp names avoid cross-instance collisions.

## Publishing an update (maintainers)

1. Update the pinned upstream model files/catalogs and regenerate/verify:
   ```bash
   python3 tools/build_catalog.py --check catalog/tinyasr-catalog.json
   python3 tools/build_translate_catalog.py --verify
   python3 tools/build_update_manifest.py --version N   # bump N whenever publishing a new manifest
   python3 tools/build_update_manifest.py --check
   ```
2. Commit `catalog/model-update-manifest.json` to `main`. Apps fetch it from the raw URL on next launch/manual
   check. Keep asset ids/file names stable (renames are rejected by the app for storage-key safety).
3. If the catalog epoch changes incompatibly, bump `catalogEpoch` in `tools/build_update_manifest.py`,
   `UPDATE_MANIFEST_CATALOG_EPOCH` in the app, and ship a new app version; older apps reject manifests with a
   newer epoch instead of misapplying them.

## Security & safety properties

- Manifest/download URLs must be `https://` (only `http://127.0.0.1`, `localhost`, `10.0.2.2` for local tests);
  redirects are re-validated and capped at 5; manifest size capped at 2 MB; per-read timeouts plus overall fetch
  deadline and coroutine cancellation checks.
- Manifest values are strictly parsed (duplicate JSON keys rejected): schema 1, catalog epoch, positive
  manifestVersion, 64-hex SHA-256 hashes, bounded sizes, safe file/id/kind/revision tokens (no `/`, `\`, `..`,
  quotes/control chars), unique ids **and** unique `file`/`downloadFile` names, correct `tt_*`/`core` translation
  namespace, complete known asset set, no raw-file renames. Unknown future assets are syntactically validated and
  ignored by older apps.
- **Anti-rollback:** `manifestVersion` must be positive, strictly greater than the last accepted version when
  content changes, and never lower than the accepted version; same-version content mutations and stale replays are
  rejected. Validation is repeated **under the shared directory lock against the persisted on-disk manifest and
  this instance's accepted state**, so a stale second repository (app + keyboard service) cannot overwrite a newer
  manifest with a replayed older one. The generator requires `--version` to increase when regenerating an existing
  manifest. The URL is fixed to `main` (mutable file, client-side monotonic anti-rollback; no server signature).
- Every downloaded update is verified twice (gzip + raw SHA-256/size); free-space preflight includes the old file
  being replaced; cancellation is checked through hashing/decompression and commit; installs use raw+meta backups
  with read-back verification and startup recovery; receipts store `rawSize` and legacy receipts are SHA-verified
  before fallback use; failed/cancelled/partial updates preserve old models and keep them resolvable offline.
- Tests cover real local-HTTP downloads, all-or-nothing rollback on failure and mid-batch cancellation, trusted
  old-model offline usability, legacy receipt corruption, startup backup recovery, stale/deleted/duplicate plans,
  rollback/same-version/unsafe/missing/renamed manifest rejection, clear-during-download, stale second repository
  refresh, controller auto/manual/deferral/busy/clear/generation flows, Settings UI/banner/FastSheet states and
  real ViewModel auto/manual manifest checks on Android.
