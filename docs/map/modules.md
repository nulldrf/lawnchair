# Module & Layer Architecture (`lawnchair` + `platform_frameworks_libs_systemui`)

This map documents how Gradle source sets, submodules, and layers fit together in Lawnchair 16 (`16-dev`).

---

## 1. Gradle Source Sets (Root App Module)

Defined in `build.gradle`:

- **`main`:** `src`, `src_plugins`, `compose/facade/core`, `compose/facade/enabled`, `compose/features`, `res`, `protos/`, `quickstep/protos_overrides/`, `AndroidManifest-common.xml`
- **`lawn`:** `lawnchair/src`, `lawnchair/res`, `lawnchair/aidl`, `lawnchair/protos/`, `lawnchair/assets`, `platform_frameworks_libs_systemui/animationlib/res`, `lawnchair/AndroidManifest.xml`
- **`withQuickstep`:** `quickstep/src`, `quickstep/dagger`, `quickstep/recents_ui_overrides/src`, `quickstep/src_protolog`, `quickstep/res`, `quickstep/recents_ui_overrides/res`, `quickstep/AndroidManifest.xml`
- **`github` / `play`:** `github/AndroidManifest.xml`, plus `quickstep/AndroidManifest-launcher.xml` for `lawnWithQuickstep{Github,Play}`

---

## 2. Gradle Subprojects (`settings.gradle`)

### A. `platform_frameworks_libs_systemui` (Git Submodule, branch `16-dev`)
Located at `platform_frameworks_libs_systemui/` (and mounted standalone at `nulldrf/platform_frameworks_libs_systemui`).

| Gradle Module | Directory | Responsibility |
|---|---|---|
| `:iconloaderlib` | `platform_frameworks_libs_systemui/iconloaderlib` | Icon loading, caching (`BaseIconCache`), themed/monochrome icons (`ThemedIconDrawable`, `MonoIconThemeController`), **plus Lawnchair extensions** under `src/app/lawnchair/icons/` (`ClockMetadata`, `IconPreferences`, `CustomAdaptiveIconDrawable`, `ExtendedBitmapDrawable`) |
| `:animationlib` | `platform_frameworks_libs_systemui/animationlib` | Shared launcher/SystemUI animation helpers |
| `:mechanics` | `platform_frameworks_libs_systemui/mechanics` | Motion mechanics & Compose motion primitives |
| `:displaylib` | `platform_frameworks_libs_systemui/displaylib` | Multi-display / external display repository helpers |
| `:searchuilib` | `platform_frameworks_libs_systemui/searchuilib` | Shared search UI components |
| `:viewcapturelib` | `platform_frameworks_libs_systemui/viewcapturelib` | View hierarchy debugging capture |
| `:msdllib` | `platform_frameworks_libs_systemui/msdllib` | Multi-sensory design language (haptics/feedback tokens) |
| `:contextualeducationlib` | `platform_frameworks_libs_systemui/contextualeducationlib` | Gesture/contextual education helpers |

### B. Vendored `systemUI/` Modules (Inside `lawnchair` Repo)
| Gradle Module | Directory | Responsibility |
|---|---|---|
| `:shared` | `systemUI/shared` | `ISystemUiProxy`, recents/system interaction contracts, shared utils |
| `:plugin` / `:plugincore` | `systemUI/plugin`, `systemUI/plugin_core` | SystemUI plugin interfaces (e.g. overlays, `LauncherOverlayManager`) |
| `:common` | `systemUI/common` | Common SystemUI data structures |
| `:log` | `systemUI/log` | Structured logging (`LogBuffer`, etc.) |
| `:animation` | `systemUI/animation` | Activity/dialog launch & transition animators |
| `:unfold` | `systemUI/unfold` | Foldable hinge/unfold transition support |
| `:utils` | `systemUI/utils` | Shared coroutine/system helpers |

### C. Compatibility, Platform & Core Support Modules
| Gradle Module | Directory | Responsibility |
|---|---|---|
| `:compatLib` | `compatLib/` | Base compat interfaces (`ActivityManagerCompat`, `ActivityOptionsCompat`, `QuickstepCompatFactory`, `RemoteTransitionCompat`, `RecentsAnimationRunnerCompat`) and `android.view`/`android.window` stubs |
| `:compatLib:compatLibV{Q,R,S,T,U,V,Baklava}` | `compatLib/compatLibV*` | Per-Android-version implementations (`ten` → `sixteen` / Baklava) |
| `:hidden-api` | `hidden-api/` | Compile-only Android hidden API stubs |
| `:wmshell` | `wmshell/` | WindowManager Shell interfaces, split-screen, desktop mode, bubbles, protos |
| `:flags` | `flags/` | Generated/overridden `Flags` & `FeatureFlagsImpl` for `launcher3`, `systemui`, `systemui.shared`, `window.flags2`, plus `DeviceConfigHelper` |
| `:dagger` | `dagger/` | Shared Dagger scope annotations (`LauncherAppSingleton`, `ActivityContextSingleton`, `ApplicationContext`) |
| `:concurrent` | `concurrent/` | Concurrency utilities |
| `:modules:widgetpicker` | `modules/widgetpicker/` | Modularized widget picker |
| `:androidx-lib` | `androidx-lib/` | Local AndroidX compatibility helpers |
| `:baseline-profile` | `baseline-profile/` | ART baseline profile generation |

---

## 3. Lawnchair Package Map (`lawnchair/src/app/lawnchair/`)

| Package | Responsibility |
|---|---|
| *(root)* | `LawnchairApp.kt`, `LawnchairLauncher.kt`, `LawnchairProcessInitializer.kt`, `DeviceProfileOverrides.kt`, `FeedBridge.kt`, `LauncherPreviewManager.kt`, `LawnchairAccessibilityService.kt`, `NotificationManager.kt` |
| `allapps/` | `LawnchairAlphabeticalAppsList`, horizontal paged drawer (`HorizontalPagedAppsLayoutManager`, `HorizontalPageSnapper`), search input/result views, drawer wallpaper blur |
| `backup/` | Backup & restore serialization + UI (`backup/ui/`) |
| `bugreport/` | In-app crash & bug reporter (`LawnchairBugReporter`, `BugReportReceiver`, `KatbinService`, `UploaderService`) |
| `data/` | Room `AppDatabase` (`schemas/app.lawnchair.data.AppDatabase`), `folder/`, `iconoverride/`, `tab/` (`DrawerTab`), `wallpaper/`, `webapp/` |
| `deck/` | Deck / home layout mode support |
| `factory/` | `LawnchairWidgetHolder` and factory overrides |
| `flowerpot/` | App categorization rules & parser (`flowerpot/parser`, `flowerpot/rules`) |
| `folder/` | Custom folder UI & behavior |
| `font/` | Custom fonts & Google Fonts (`font/googlefonts/`) |
| `gestures/` | Gesture config, types, handlers, and settings UI |
| `hotseat/` | Custom hotseat / dock styling & behavior |
| `icons/` | Icon packs (`iconpack/`), icon picker (`picker/`), custom shapes (`shape/`), themed icon integration |
| `nexuslauncher/` | Pixel/Nexus Launcher compatibility hooks |
| `override/` | Customization dialogs (`CustomizeDialog`, `CustomizeFolderSheet`, `DrawerFolderMembershipSection`) |
| `overview/` | Lawnchair Recents/Overview customizations |
| `predictions/` | App predictions integration |
| `preferences/` & `preferences2/` | Legacy adapter (`PreferenceAdapter`) and DataStore-backed `PreferenceManager2`, `IdpPreference`, `ReloadHelper`, `SharedPreferencesMigration` |
| `qsb/` | Quick Search Bar & search providers (`qsb/providers/`) |
| `root/` | Root / QuickSwitch integration |
| `search/` | Search algorithms (`algorithms/`), adapters (`adapter/`), result models (`model/`) |
| `smartspace/` | At-a-Glance / Smartspace models & providers (`provider/`) |
| `taskbar/` | Lawnchair taskbar & taskbar All Apps overrides |
| `theme/` | Dynamic color (`color/`) & drawable theming (`drawable/`) |
| `ui/` | Jetpack Compose settings (`ui/preferences/`, `destinations/`, `navigation/`, `components/`), popups (`ui/popup/`), theme (`ui/theme/`) |
| `views/` | Custom views, components, and overlays |
| `wallpaper/` | Wallpaper helpers & integrations |
| `widget/` | Widget helpers, models, shortcuts, and UI |
