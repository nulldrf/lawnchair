![Lawnchair 16 Release Banner](https://raw.githubusercontent.com/nulldrf/lawnchair/16-dev/docs/assets/release-banner.webp)

Sync with upstream

Different from Lawnchair v16.261223:

### New Features
- **New Setup Wizard:** A Material 3 Expressive onboarding flow with animated welcome, permissions, and default home setup.
- **Smarter App Search:** Search now learns from how you use apps and ranks them higher, supports multilingual matching (Arabic, accented Latin, Pinyin, Kana, and Hangul initials), and lets you hide private space apps from results.
- **Better Search Calculator:** Added support for percentages, math functions, grouping, implicit multiplication, and cleaner math symbols.
- **Shizuku Blur Fallback:** Live wallpaper blur support through Shizuku, plus glass panes in the tablet widget picker.
- **Glass Blur:** New in-app glass blur (with a Liquid Glass look) for sheets and menus. HokoBlur now lives inside the "Glass & blur" style with one simple 10–150% strength slider, and each blur mode stays separate.
- **Automatic Backups:** Schedule periodic backups and choose what to include. Backup and restore is now more reliable, including widgets and profiles.
- **Smoother App Closing Animation:** A new app-closing animation that flows back into the icon on any phone brand.
- **Smartspace Date & Time Format:** Custom date/time format, language, and capitalization for At a Glance.
- **Hide Notification Dots:** A toggle to hide dots inside Lawnchair without removing notification access.
- **Hide Shortcut Parent Badges:** Option to hide the small app badge on shortcut icons.
- **Tilt & Suggestions Previews:** New animated preview banners in the switch pages screen.

### Design & Visuals
- **Cleaner Drawer Look:** Home screen and dock are hidden behind the translucent app drawer on phones; suggestion rows now match the A–Z list.
- **Better Fonts & Colors:** Custom fonts now apply properly over variable font styles and across the app drawer, folders, and shortcuts; enabled rounded Google Sans Flex for text and labels; colors follow the wallpaper consistently across all color options.
- **Material Symbols Everywhere:** Smartspace and more settings icons moved to the new Material Symbols set, with a new Glass & blur icon.
- **Polished Settings:** Tidier Tilt and folder edit sheets, cleaner reorderable lists, wallpaper picker checkmark color, app list overscroll no longer overlaps the search bar, and better screen-reader labels on search bar buttons.

### Performance & Fixes
- **Suggested Apps:** No more duplicate apps, and hidden, paused, or disabled apps are filtered out.
- **Folders & Badges:** Notification counts add up correctly and stay after rearranging; drawer folders keep apps after icon changes, sort like the drawer, and use full-width labels.
- **Custom App Names:** Kept saved across icon cache reloads.
- **Drawer & Widgets:** Fixed reduced-animation drawer opening, widget picker gaps with hidden gesture bar, and odd spacing on custom grids.
- **Stability Fixes:** Fixed crashes when the active database was cleaned up, in hotseat prediction, on older Android versions, and when dragging shortcuts while the home screen is locked.
- **Smoother Folder Closing:** No more spring overshoot when closing folders (including custom folder shapes), and cover folder icons no longer clip.
- **Backup Fixes:** Automatic backups save to the right file type, prune old ones correctly, and keep database settings intact.
- **Haptics & Settings:** Restored color picker haptics and a consistent look for search provider and font screens.
- **Home Screen & Drawer:** Fixed the Work tab spacing, landscape At a Glance padding, home flash during setup, and icons losing their smart background while dragging.
- **Better Battery:** The sleep gesture with root is faster and times out safely.

### Notes
- This release includes 2 app versions: the normal Lawnchair (`app.lawnchair`) and the Play Store flavor (`app.lawnchair.play`).
- There is no difference between them—all features are the same since restrictions were removed. The Play Store flavor is just provided so apps that flag sideloaded apps as "risky" won't complain. If you run into that, install the `app.lawnchair.play` version instead.
- Tablet and foldable support has only been tested on an emulator so far (not on real devices), so your experience may vary.
- QuickSwitch has not been fixed in this release. It only uses the support made by the Lawnchair team, so it's limited for now.
- Google Feed isn't working and there's no stable fix for normal usage. It only works if you're rooted or install Lawnchair as a system app.
- Some new features have only been verified on a few devices. Your experience may vary, so expect bugs.
