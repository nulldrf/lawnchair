# Lawnchair 16 (`16-dev`) Agent & Developer Guide

This repository (`nulldrf/lawnchair`) builds **Lawnchair 16** on top of **AOSP Launcher3 + Quickstep + SystemUI libs** (`minSdk = 26`, `targetSdk = 37`, submodule `platform_frameworks_libs_systemui` on `16-dev`).

Use this file to jump straight to the right layer and entry point instead of scanning the full tree (~7.6k files).

---

## 1. Quick Navigation Maps

Read only the map relevant to your task:

- **Layer & module boundaries:** `docs/map/modules.md`
- **Feature → exact files (Lawnchair ↔ Launcher3 ↔ Quickstep ↔ SystemUI):** `docs/map/features.md`
- **Bug, crash, error-code & Android 16 rebase triage:** `docs/map/troubleshooting.md`
- **Auto-generated Logcat `TAG` & key symbol index:** `docs/map/generated_index.md` (opt-in refresh via `python3 tools/gen_code_index.py`)

---

## 2. The 5-Layer Stack (Check Before Editing!)

When fixing bugs or porting features, always check whether **Lawnchair overrides AOSP** before editing `src/` or `quickstep/`:

| Layer | Path | Owns |
|---|---|---|
| **1. Lawnchair** | `lawnchair/src/app/lawnchair/` | `LawnchairApp`, `LawnchairLauncher`, Compose settings (`ui/preferences/`), `PreferenceManager2`, Room `AppDatabase`, icons/packs, custom drawer tabs/folders, search/QSB, smartspace, gestures, backup, bugreport |
| **2. AOSP Launcher3** | `src/com/android/launcher3/` | Core `Launcher`, `LauncherModel`, `DeviceProfile`, `InvariantDeviceProfile`, `CellLayout`, `Hotseat`, `allapps/`, `folder/`, `dragndrop/`, `widget/` |
| **3. Quickstep** | `quickstep/src/com/android/quickstep/` (+ `quickstep/recents_ui_overrides/`) | Recents/Overview, swipe-up handlers (`AbsSwipeUpHandler`, `LauncherSwipeHandlerV2`), `GestureState`, `inputconsumers/`, Taskbar, `fallback/` |
| **4. Compat & Hidden API** | `compatLib/compatLibV{Q,R,S,T,U,V,Baklava}`, `hidden-api/`, `wmshell/` | Per-Android-version bridges (`QuickstepCompatFactory*`, `ActivityManagerCompat*`, `ActivityOptionsCompat*`) and WindowManager Shell stubs |
| **5. SystemUI Libs (2 places!)** | `platform_frameworks_libs_systemui/` (submodule) **and** `systemUI/` (vendored) | Submodule: `iconloaderlib` (also contains `app.lawnchair.icons.*`), `animationlib`, `mechanics`, `displaylib`, `searchuilib`, `viewcapturelib`, `msdllib`, `contextualeducationlib`. Vendored: `shared`, `plugin`, `plugin_core`, `common`, `log`, `animation`, `unfold`, `utils`, `viewcapture`. |

---

## 3. Build Variants & Flags

- **Flavor dimensions** (`build.gradle`): `app` (`lawn`) × `recents` (`withQuickstep`) × `channel` (`play` [default] | `github`).
  - Typical debug build task: `./gradlew assembleLawnWithQuickstepPlayDebug` or `./gradlew assembleLawnWithQuickstepGithubDebug`.
- **Feature flags:**
  - AOSP / SystemUI / WM flags live in `flags/src/com/android/{launcher3,systemui,window/flags2}/Flags.java` and `FeatureFlagsImpl.java` (and `aconfig/`).
  - Lawnchair user-facing toggles live in `lawnchair/src/app/lawnchair/preferences2/PreferenceManager2.kt` (DataStore) and `lawnchair/src/app/lawnchair/preferences/PreferenceAdapter.kt`.
- **Dagger DI:** `dagger/`, `src/com/android/launcher3/dagger/`, `quickstep/dagger/`.

---

## 4. Fast Search Rules

- **Never list all files** to find code. Use targeted `rg` scoped to the layer first:
  - Lawnchair code: `rg "<pattern>" lawnchair/src`
  - Core Launcher3: `rg "<pattern>" src`
  - Recents/Gestures: `rg "<pattern>" quickstep`
  - SystemUI submodule: `rg "<pattern>" platform_frameworks_libs_systemui` (or `/home/antigravity/nulldrf/platform_frameworks_libs_systemui`)
- **Logcat TAG lookup:** `rg 'TAG\s*=\s*"<TagName>"'` or check `docs/map/generated_index.md`.
- **When porting a feature to Lawnchair 16:**
  1. Check `docs/map/features.md` to locate both the AOSP hook and the Lawnchair override.
  2. Check `compatLib/` + `flags/` if the feature touches platform APIs or Android 16 (`Baklava`) behavior.
  3. Keep edits minimal in AOSP `src/` / `quickstep/` and prefer wiring customization through `lawnchair/src/app/lawnchair/` when possible so future AOSP rebases stay clean.

---

## 5. Pre-Push Verification

- **Before pushing code changes to `16-dev`**, run:
  - `./gradlew spotlessCheck`
  - `./gradlew assembleLawnWithQuickstepGithubDebug` (or at minimum `compileLawnWithQuickstepGithubDebugKotlin compileLawnWithQuickstepGithubDebugJavaWithJavac`)
- **Submodule check:** `platform_frameworks_libs_systemui` may be cloned as a sibling repo instead of initialized inside `lawnchair/`. Ensure it is populated/synced before building. When modifying both repos, push `platform_frameworks_libs_systemui` first, then update the submodule pointer in `lawnchair`.
- **Skip Gradle only when appropriate:** Doc-only or `[skip ci]` commits don't need a full Gradle build (still validate JSON/YAML syntax when editing workflows or Lottie assets).
- **Be explicit if blocked:** If a local build cannot run, clearly state why before pushing (or wait for the user's confirmation).
