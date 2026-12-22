# Lawnchair 16 Bug, Crash & Error-Code Triage Guide

Use this guide to map a **stack trace, exception, logcat tag, or regression** straight to the files most likely responsible — especially during **Android 16 (`16-dev` / Baklava) stabilization** and **feature porting**.

---

## 1. Crash / Exception → Likely Files

| Error / Symptom | First Places to Check |
|---|---|
| **`NoSuchMethodError`, `NoSuchFieldError`, `NoClassDefFoundError`, `AbstractMethodError`, `LinkageError`** on Android 14/15/16 | 1. `compatLib/compatLibVBaklava/` (Android 16) or `compatLibV{U,V}/`<br>2. `hidden-api/` stubs vs actual runtime ROM API<br>3. `wmshell/` and `systemUI/shared/` AIDL/parcelable mismatches |
| **`SecurityException` / permission denied** on Quickstep or Recents | `quickstep/AndroidManifest*.xml`, `lawnchair/AndroidManifest.xml`, `lawnchair/src/app/lawnchair/root/`, `compatLib/compatLibV*/ActivityManagerCompat*.java` |
| **Recents / swipe-up freezes, blank overview, or gesture stuck** | 1. `quickstep/src/com/android/quickstep/AbsSwipeUpHandler.java` & `LauncherSwipeHandlerV2.java`<br>2. `quickstep/src/com/android/quickstep/GestureState.java` & `MultiStateCallback.java`<br>3. `quickstep/src/com/android/quickstep/inputconsumers/`<br>4. `lawnchair/src/app/lawnchair/overview/` |
| **App drawer tabs / folders resetting, scroll hijack, or wrong tab items** | 1. `lawnchair/src/app/lawnchair/allapps/LawnchairAlphabeticalAppsList.kt`<br>2. `lawnchair/src/app/lawnchair/data/tab/DrawerTab.kt` & `data/folder/`<br>3. `lawnchair/src/app/lawnchair/override/CustomizeFolderSheet.kt` & `DrawerFolderMembershipSection.kt`<br>4. `src/com/android/launcher3/allapps/ActivityAllAppsContainerView.java` |
| **Icons missing, wrong shape, broken clock/themed icon, or `ClassCastException` in icon cache** | 1. `platform_frameworks_libs_systemui/iconloaderlib/src/app/lawnchair/icons/` (`ClockMetadata`, `CustomAdaptiveIconDrawable`, `ExtendedBitmapDrawable`)<br>2. `platform_frameworks_libs_systemui/iconloaderlib/src/com/android/launcher3/icons/` (`BaseIconCache`, `IconProvider`, `mono/ThemedIconDrawable`)<br>3. `lawnchair/src/app/lawnchair/icons/` & `LawnchairActivityCachingLogic.kt` |
| **Grid / hotseat / padding / inset layout glitches** | `lawnchair/src/app/lawnchair/DeviceProfileOverrides.kt`, `SearchBarInsetsHandler.kt`, `src/com/android/launcher3/DeviceProfile.java`, `InvariantDeviceProfile.java` |
| **Room DB migration crash (`IllegalStateException: Room cannot verify the data integrity`)** | `lawnchair/src/app/lawnchair/data/AppDatabase.kt`, `schemas/app.lawnchair.data.AppDatabase/` |
| **Preference not applying or requiring restart** | `lawnchair/src/app/lawnchair/preferences2/PreferenceManager2.kt`, `ReloadHelper.kt`, `CachedPreferencesDataStore.kt`, `IdpPreference.kt` |
| **AOSP Feature Flag behavior mismatch** | `flags/src/com/android/launcher3/FeatureFlagsImpl.java`, `flags/src/com/android/systemui/FeatureFlagsImpl.java`, `flags/src/com/android/window/flags2/FeatureFlagsImpl.java`, `aconfig/` |
| **Widget host / preview / resize crash** | `lawnchair/src/app/lawnchair/factory/LawnchairWidgetHolder.kt`, `LawnchairAppWidgetHostView.kt`, `HeadlessWidgetsManager.kt`, `modules/widgetpicker/` |
| **Gradle / Proto / Compose build failures** | `build.gradle` (sourceSets + `generate*Proto` wiring), `settings.gradle`, `gradle/libs.versions.toml`, `compose_compiler_config.conf` |

---

## 2. In-App Crash & Bug Report Pipeline

If a user sends a Lawnchair crash report or you want to inspect how uncaught exceptions are captured/uploaded:
- **Crash handler & reporter:** `lawnchair/src/app/lawnchair/bugreport/LawnchairBugReporter.kt`
- **Broadcast receiver & notification:** `lawnchair/src/app/lawnchair/bugreport/BugReportReceiver.kt`
- **Report model & upload:** `BugReport.kt`, `UploaderService.kt`, `KatbinService.kt`, `UploaderUtils.kt`

---

## 3. Fast Logcat Triage Commands

When you have a logcat tag or error string, run these directly from the repo root (milliseconds, always reflects uncommitted edits):

```bash
# Find which file defines a Logcat TAG
rg 'TAG\s*=\s*"YourTagHere"' lawnchair/src src quickstep platform_frameworks_libs_systemui systemUI

# Find where an error message string or exception is thrown
rg "exact error text" lawnchair/src src quickstep platform_frameworks_libs_systemui

# Check if an AOSP feature flag is enabled or stubbed
rg "flagMethodName" flags/ aconfig/

# Check Android 16 (Baklava) vs Android 15 (V) compat differences
rg "CompatFactory|ActivityManagerCompat|ActivityOptionsCompat" compatLib/
```

For a browsable table of Logcat `TAG`s, `compatLib` shims, Room DAOs, and Compose settings screens, see `docs/map/generated_index.md`.

---

## 4. Checklist When Porting a Feature to Lawnchair 16

1. **Locate the AOSP base + Lawnchair hook** in `docs/map/features.md`.
2. **Check AOSP 16 flag gating** in `flags/` — many Launcher3 16 features are behind `Flags.*()` checks that may return `false` in `FeatureFlagsImpl.java`.
3. **Check `platform_frameworks_libs_systemui` (`16-dev`)** — icon, animation, display, and search APIs often changed in the submodule alongside Launcher3.
4. **Check `compatLib/`** — if the feature calls a new Android 16 system API, add/update the method on `compatLibVBaklava` with safe fallbacks for `V`/`U`/earlier versions (`minSdk = 26`).
5. **Prefer `PreferenceManager2`** (`preferences2/`) for any new user setting, and wire its UI in `lawnchair/src/app/lawnchair/ui/preferences/destinations/`.
6. **Verify Room schema** — if you touch any `@Entity` in `lawnchair/src/app/lawnchair/data/`, bump the DB version in `AppDatabase.kt`, add a migration, and export the schema under `schemas/app.lawnchair.data.AppDatabase/`.
