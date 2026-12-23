![Lawnchair 16 Release Banner](https://raw.githubusercontent.com/nulldrf/lawnchair/16-dev/docs/assets/release-banner.webp)

Sync with upstream

Differences from Lawnchair 16 upstream:

### New Features
- **True Material 3 Expressive & Color Engines:** Full Material 3 Expressive theming with all 3 Material color specs (2021, 2025, and 2026, including CMF style), plus the classic kdrag0n Monet engine brought back.
- **Redesigned Home Screen Edit Mode:** Free-drag page reordering, page removal, add-page preview, and quick actions.
- **LawnDeck Improvements:** Moved into Home Screen settings and added a new Flat Mode (on by default) that groups or detaches folders live, sorts ungrouped apps A–Z, and keeps app drawer entry points disabled.
- **Widget Stacks:** Stack multiple widgets in one spot and swipe between them, with an easy editor to add, reorder, or resize them.
- **Horizontal App Drawer:** Switch to a side-scrolling paged app drawer with its own customizable grid.
- **Smoother App Drawer:** Springy Material 3 Expressive motion and stretch overscroll, plus custom drawer background color and opacity.
- **Bottom Search Bar:** Move the app drawer search bar to the bottom for easier one-handed use.
- **AI Chat in Search:** Added AI chat search providers (Claude, Perplexity, DeepSeek, Grok, Copilot, Qwen, and more).
- **Unit Converter:** Convert units right from the app drawer search, even offline.
- **Folder Cover Mode (own version):** Make a folder look like a single app icon—tap to launch the first app, or swipe to open the folder. Built separately from upstream's version, with a Material 3 Expressive settings sheet.
- **Big 2×2 Folders:** Turn any home screen folder into a large 2×2 folder that opens with one tap, with support for Cover Mode and custom icons.
- **App Drawer Folders:** Add or remove apps from drawer folders straight from the app's customize sheet.
- **Web Apps (PWAs) & Shortcuts:** Support for web apps in the app drawer and shortcut customization.
- **Custom Icons:** Pick any image as an app or folder icon and crop it, plus a quick-pick strip for folder icons.
- **Material 3 Expressive Icon & Folder Shapes:** New Material 3 Expressive shapes for icons and folders with a redesigned shape picker.
- **Proper App Icon Masking:** Replaced plain white masking with a custom background that fits each app icon nicely.
- **Stack Multiple Icon Packs:** Combine multiple icon packs at once and drag to set their priority order.
- **Wallpapers Screen:** A new place to browse, apply, and revisit your recent wallpapers.
- **Better Landscape Mode:** Rewrote landscape mode for phones with a Samsung One UI-style layout.
- **Settings Search:** Quickly find options inside Lawnchair Settings, with quick toggles right in the search results.
- **More Customization:** Multi-line app labels on the home screen and dock, custom text colors, classic app opening animations, and always-visible page dots.
- **More Weather & Calendar Options:** Restored custom weather data and classic weather icons, AccuWeather and OpenWeather support, and a Hijri (Islamic) calendar option for At a Glance.
- **In-App Updates:** Updates now come straight from this fork, with a nicer changelog view.
- **Custom App Drawer Tabs:** Create your own drawer tabs with chosen apps and folders, with smooth swipe and selection animations.
- **Pure Black AMOLED Theme:** New AMOLED dark theme toggle that applies across the launcher and settings.
- **More Search Providers:** Added SearXNG, a custom search provider, and an option to search the web when you press Enter.
- **More Gestures:** Pinch in/out, two-finger rotation, and shake gestures, with an adjustable shake sensitivity.
- **Better Crash Reports:** A redesigned crash report screen that stays open after a crash.
- **More Languages:** Translations added for extra feature text in 57 languages.

### Design & Visuals
- **Material 3 Expressive UI:** Redesigned settings dashboard, pop-up sheets with smoother drag animations, font picker, shape picker, Color Style screen, theme switcher, and live previews.
- **New Material Symbols Icons:** Switched most icons across the app to the new Material Symbols icons from Google.
- **Easier Settings:** Search bars on app list screens, cleaner permission refresh, and dialogs that fit properly when rotated.
- **Polished Colors:** Updated colors across the UI and search bar (including the 2025 Google "G" style).
- **Custom Blur Background:** Replaced system-dependent blur with a custom blur for the app drawer and Lawnchair Settings.
- **Cleaner Icons:** Fixed gaps, alignment, and masking issues on third-party icon packs, themed icons, and custom icon shapes.

### Performance & Fixes
- **Better Battery & Speed:** Lower memory usage, smarter background pausing for widgets and At a Glance, faster startup, and quicker Light/Dark theme switching.
- **Tablets & Foldables:** Better grid, taskbar, and settings layout on large screens.
- **Accessibility:** Improved TalkBack support across settings, search, and folders.
- **More Reliable Widgets:** Fixed widgets disappearing, cropping, losing rounded corners, or crashing.
- **App Install & Notification Fixes:** Fixed auto-adding newly installed apps, install progress rings, app drawer refresh, and notification dots on drawer folders, open folders, and search results.
- **Stability Fixes:** Fixed a home screen freeze, a crash on Android 11 and older, restored proper At a Glance sizing, kept custom app names saved after reloads or app archiving, improved widget and At a Glance stability across Android 8–17, fixed work profile shortcut crashes, and fixed various folder, rotation, drawer tab, and preview issues.

### Notes
- This release includes 2 app versions: the normal Lawnchair (`app.lawnchair`) and the Play Store flavor (`app.lawnchair.play`).
- There is no difference between them—all features are the same since restrictions were removed. The Play Store flavor is just provided so apps that flag sideloaded apps as "risky" won't complain. If you run into that, install the `app.lawnchair.play` version instead.
- Tablet and foldable support has only been tested on an emulator so far (not on real devices), so your experience may vary.
- QuickSwitch has not been fixed in this release. It only uses the support made by the Lawnchair team, so it's limited for now.
- Google Feed isn't working and there's no stable fix for normal usage. It only works if you're rooted or install Lawnchair as a system app.
- Some new features have only been verified on a few devices. Your experience may vary, so expect some bugs.
