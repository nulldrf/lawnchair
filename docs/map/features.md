# Feature → File Lookup Map

Use this table to jump straight to both the **Lawnchair override** and the **underlying AOSP Launcher3 / Quickstep / SystemUI** code for any feature.

---

## 1. Core Lifecycle, Layout & Grid

| Feature | Lawnchair Layer (`lawnchair/src/app/lawnchair/`) | AOSP / Quickstep / SystemUI Layer |
|---|---|---|
| **App Startup & Process Init** | `LawnchairApp.kt`, `LawnchairProcessInitializer.kt`, `LawnchairLauncher.kt` | `src/com/android/launcher3/LauncherApplication.java`, `Launcher.java`, `LauncherAppState.kt` |
| **Dependency Injection (Dagger)** | `LawnchairApp.kt` | `dagger/`, `src/com/android/launcher3/dagger/`, `quickstep/dagger/` |
| **Grid, Sizing & DeviceProfile** | `DeviceProfileOverrides.kt`, `preferences2/IdpPreference.kt` | `src/com/android/launcher3/DeviceProfile.java`, `InvariantDeviceProfile.java`, `deviceprofile/`, `CellLayout.java` |
| **Workspace & Drag-and-Drop** | `deck/`, `override/CustomizeDialog.kt` | `src/com/android/launcher3/Workspace.java`, `dragndrop/`, `DropTargetBar.java`, `DropTargetHandler.kt` |
| **Hotseat / Dock** | `hotseat/`, `qsb/` | `src/com/android/launcher3/Hotseat.java` |
| **Folders (Home & Drawer)** | `folder/`, `data/folder/`, `override/CustomizeFolderSheet.kt`, `override/DrawerFolderMembershipSection.kt` | `src/com/android/launcher3/folder/` |

---

## 2. App Drawer (All Apps), Tabs & Search

| Feature | Lawnchair Layer (`lawnchair/src/app/lawnchair/`) | AOSP / Quickstep / SystemUI Layer |
|---|---|---|
| **App Drawer & Custom Tabs** | `allapps/LawnchairAlphabeticalAppsList.kt`, `data/tab/DrawerTab.kt`, `allapps/HorizontalPagedAppsLayoutManager.kt`, `allapps/HorizontalPageSnapper.kt`, `allapps/DrawerWallpaperBlurHelper.kt` | `src/com/android/launcher3/allapps/` (e.g. `ActivityAllAppsContainerView`, `AlphabeticalAppsList`, `AllAppsPagedView`) |
| **App Drawer & Global Search** | `search/algorithms/`, `search/adapter/`, `search/model/`, `allapps/AllAppsSearchInput.kt`, `allapps/views/Search*.kt` | `src/com/android/launcher3/allapps/search/`, `platform_frameworks_libs_systemui/searchuilib/` |
| **Quick Search Bar (QSB)** | `qsb/`, `qsb/providers/`, `SearchBarInsetsHandler.kt`, `SearchBarStateHandler.kt` | `src/com/android/launcher3/qsb/` |
| **App Categorization (Flowerpot)** | `flowerpot/` (`parser/`, `rules/`) | — (Lawnchair-only) |
| **Web Apps** | `data/webapp/` | — (Lawnchair-only) |

---

## 3. Icons, Theming, Fonts & Smartspace

| Feature | Lawnchair Layer (`lawnchair/src/app/lawnchair/`) | AOSP / Quickstep / SystemUI Layer |
|---|---|---|
| **Icon Packs, Shapes & Overrides** | `icons/`, `icons/iconpack/`, `icons/picker/`, `icons/shape/`, `data/iconoverride/`, `LawnchairActivityCachingLogic.kt` | `platform_frameworks_libs_systemui/iconloaderlib/src/com/android/launcher3/icons/` **and** `platform_frameworks_libs_systemui/iconloaderlib/src/app/lawnchair/icons/`, `src/com/android/launcher3/icons/` |
| **Themed / Monochrome Icons & Clocks** | `icons/`, `theme/` | `platform_frameworks_libs_systemui/iconloaderlib/src/com/android/launcher3/icons/mono/` (`ThemedIconDrawable`, `MonoIconThemeController`), `iconloaderlib/src/app/lawnchair/icons/ClockMetadata.kt` |
| **Colors, Wallpapers & Blur** | `AccentColorExtractor.java`, `theme/color/`, `theme/drawable/`, `wallpaper/`, `data/wallpaper/`, `ui/preferences/SettingsWallpaperBlurHelper.kt` | `src/com/android/launcher3/graphics/` |
| **Custom Fonts** | `font/`, `font/googlefonts/` | — (Lawnchair-only) |
| **Smartspace / At-a-Glance** | `smartspace/model/`, `smartspace/provider/` | `src/com/android/launcher3/qsb/` (or `nexuslauncher/`) |
| **Google Feed / Minus-One Overlay** | `FeedBridge.kt`, `views/overlay/` | `systemUI/plugin/` (`LauncherOverlayManager`) |

---

## 4. Quickstep, Recents, Taskbar & Gestures

| Feature | Lawnchair Layer (`lawnchair/src/app/lawnchair/`) | AOSP / Quickstep / SystemUI Layer |
|---|---|---|
| **Recents / Overview & QuickSwitch** | `overview/`, `root/` | `quickstep/src/com/android/quickstep/`, `quickstep/recents_ui_overrides/src/`, `wmshell/`, `systemUI/shared/` |
| **Swipe-Up & Navigation Gestures** | `gestures/` (`config/`, `handlers/`, `type/`, `ui/`) | `quickstep/src/com/android/quickstep/AbsSwipeUpHandler.java`, `LauncherSwipeHandlerV2.java`, `GestureState.java`, `inputconsumers/`, `LauncherBackAnimationController.java` |
| **Taskbar & Desktop / Multi-Display** | `taskbar/`, `taskbar/allapps/` | `quickstep/src/com/android/launcher3/taskbar/`, `quickstep/src/com/android/quickstep/DisplayModel.kt`, `platform_frameworks_libs_systemui/displaylib/`, `wmshell/` |
| **Android 10–16 Platform Compat** | `compatLib/` (module) | `compatLib/compatLibV{Q,R,S,T,U,V,Baklava}/src/main/java/app/lawnchair/compatlib/*`, `hidden-api/` |

---

## 5. Settings, Preferences, Backup, Widgets & Bug Reports

| Feature | Lawnchair Layer (`lawnchair/src/app/lawnchair/`) | AOSP / Quickstep / SystemUI Layer |
|---|---|---|
| **Compose Settings UI** | `ui/preferences/` (`PreferenceActivity.kt`, `Preferences.kt`, `PreferenceViewModel.kt`, `destinations/`, `navigation/`, `components/`) | — (Lawnchair-only) |
| **Preferences Storage & Reload** | `preferences2/PreferenceManager2.kt`, `CachedPreferencesDataStore.kt`, `ReloadHelper.kt`, `SharedPreferencesMigration.kt`, `preferences/PreferenceAdapter.kt` | `src/com/android/launcher3/LauncherPrefs.kt` |
| **Room Database & Migrations** | `data/AppDatabase.kt`, `data/Converters.kt`, `schemas/app.lawnchair.data.AppDatabase/` | — (Lawnchair-only) |
| **Backup & Restore** | `backup/`, `backup/ui/` | `src/com/android/launcher3/backuprestore/`, `LauncherBackupAgent.java` |
| **Widgets & Widget Picker** | `widget/`, `factory/LawnchairWidgetHolder.kt`, `HeadlessWidgetsManager.kt`, `LawnchairAppWidgetHostView.kt` | `src/com/android/launcher3/widget/`, `modules/widgetpicker/` |
| **Crash & Bug Reporting** | `bugreport/LawnchairBugReporter.kt`, `BugReportReceiver.kt`, `BugReport.kt`, `KatbinService.kt`, `UploaderService.kt` | `systemUI/log/`, `platform_frameworks_libs_systemui/viewcapturelib/` |
