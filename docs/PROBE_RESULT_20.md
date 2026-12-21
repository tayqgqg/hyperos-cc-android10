# Probe result 20 (v0.24 run) / v0.25

- showPanel(false,false) now returns without throwing, so the WindowUtils fallback from v0.24 was not what unblocked it: `PATCH WindowUtils failed: NoClassDefFoundError android.view.WindowMetrics`. `getDeclaredMethods()` on `miuix.core.util.WindowUtils` itself throws (its signatures mention the API 30 type), so no hook was installed. The panel inflate of `favorite_controls` still failed with `NoSuchMethodError getMaximumWindowMetrics` (swallowed by the dispatch guard).
- Tree after showPanel: MainPanelRecyclerView has 6 children (MediaPlayerPanel, 2x ToggleSliderView, a footer row, 2 spaces), all `a=0.0`. render2 is the plain background. The enter animation (`SpreadRowsAnimator.changeExpandWithCompleteEffect`) was started inside the same main-thread message that drew the bitmap, so it never ran a frame.
- BrightnessSliderController: `NoClassDefFoundError android.view.Choreographer$VsyncCallback` (API 33), swallowed by the guard.
- DeviceCenterEntryController / DeviceControlsEntryController: `KeyguardManager.addKeyguardLockedStateListener` (API 33), swallowed by the guard.
- mainstack.txt: the main thread was busy (Dagger class loading, then our own tree dump and PNG compress), not hung.
- STUBCHK: 85 problems, all in SystemUI's own A10 plugin classes (QSTile, DetailAdapter, QSIconView) or unrelated classes (dynamic island, focus notification, MiPlay).

v0.25:
- host-shims: `android.view.WindowMetrics`, `Choreographer$FrameData`, `Choreographer$VsyncCallback` placeholders, so reflection on those plugin classes works.
- `patchWindowUtils`: if `getDeclaredMethods()` still fails, hook `getScreenSize`, `getWindowSize`, ... by exact signature.
- Part B: after showPanel the main thread is released for 1800 ms before drawing. `hypercc_render2.png` is the panel as the animation left it; `hypercc_render3.png` is drawn after forcing alpha, translation and scale of every visible view to rest values (count logged in `B forced rest state`).
- `B tree` lines now show `@left,top`, translation and scale.
- onDestroy / dumpDeps / getExpandState now run after the delayed render.

# Probe result 21 (v0.25 run) / v0.26

- v0.25 part B died at 05:14:16 (UNCAUGHT on main, then DEATH CALL killProcess), before render2/render3. The files the user pulled were older (v0.24) ones; render3 never existed. hypercc_probe.txt was then overwritten by the post-crash run (part B skipped).
- Cause: the `Choreographer$VsyncCallback` shim added in v0.25. miuix `AnimationHandler` picks `FrameCallbackProvider33` when that class exists, which calls `Choreographer.postVsyncCallback` (API 33): `NoSuchMethodError` from `MiuiColorTransitionAnim.transition` (volume panel). Without the shim the class is missing and miuix falls back to the old provider (v0.24 behaviour). Shims for class-presence checks must not be added blindly.
- WindowUtils hooks now installed (getScreenSize x3, getScreenSizeDp, getWindowSize x6, getWindowSizeDp x2, getWindowsBounds). `getScreenSize(WindowManager, Context, Point)` returns void and fills the Point, which the hook did not handle.
- mainstack: with the main thread free, the secondary panels (MiPlay detail view, volume panel) initialise from idle handlers.

v0.26: Choreographer shims removed; WindowUtils hook fills out-params of void methods (and converts for *Dp); idle-handler guard for `secondary.volume.a` / `secondary.media.a`; a run that skips part B writes `hypercc_probe_noB.txt` instead of overwriting `hypercc_probe.txt`.

# Probe result 22 (v0.26 run) / v0.27

- Same crash as v0.25 although the Choreographer shims were gone from the zip: `unzip -o` does not delete files, so the repo still held the v0.25 shim sources and CI kept building them. The persisting crash is consistent with miuix choosing `FrameCallbackProvider33` because `Choreographer$VsyncCallback` resolves.
- Progress: WindowUtils hooks work (`getScreenSize (void) filled 1 out-param(s) with 1080x2047`), idle guards installed, panels initialise on idle (media: `MiPlayVolumeBar` -> `SeekBarBackGroundShapeDrawable.startUnPressedAnim` -> same NoSuchMethodError; volume: `MiuiColorTransitionAnim.transition`).
- DeviceControlPanelController: `UserStructure.<init>` calls `Context.createContextAsUser` (API 30) via ControlsControllerImpl (device controls, not needed for the main panel yet).

v0.27: build.gradle excludes `android/view/Choreographer*` from the shim sources (so stale files cannot be built); skip `FrameCallbackProvider33.postFrameCallback` if it is ever used; nested main-loop guard (`MAINGUARD`) swallowing exceptions from plugin code so the run reaches render2/render3; AnimationHandler member dump.

# Probe result 23 (v0.27 run) / v0.28

- First complete part B run: showPanel returned, MAINGUARD swallowed the leftover `Choreographer$VsyncCallback` NoClassDefFoundError, render2/render3 written, getExpandState = EXPANDED, onDestroy returned, "part B finished". SystemUI stayed alive.
- The animation did run now (alpha/scale/translation of the items are at rest values), but render, render2, render3 are all 0%.
- Layout: MainPanelRecyclerView (825x2047) holds a Space of 825x2047 at y=0, then MediaPlayerPanel @17,2064, ToggleSliderView @17,2477 and @17,2890, a LinearLayout @0,3322. Every item is below the visible area and the ancestors clip, so nothing is drawn.

v0.28: render4 draws the full content height (up to 4096 px) with clipping disabled; `B item` lines report how many pixels each recycler child paints on its own.

# Probe result 24 (v0.28 run) / v0.29

- render4 shows the real UI: MediaPlayerPanel, two ToggleSliderViews (brightness, volume) and the Edit button all paint (ink 99%). Nothing is wrong with drawing; the content simply sits below the screen.
- Cause: the first recycler item is an INVISIBLE `Space` of 825x2047 (the recycler's own height), so every real item starts at y=2064. Still unknown whether the plugin sizes it from a host value (getCombinedHeaderHeight returns the default 0, ControlCenterHeader/ShadeSwitchController are no-op proxies) or from a layout manager flag.
- No tile grid appears: MiuiQSHost is a no-op proxy (getTiles -> empty), so the quick-settings tiles have nothing to show. Next step after the spacer.

v0.29: logs the recycler layout manager/adapter and the Space's LayoutParams, then collapses oversize Spaces to 120px and writes `hypercc_render5.png` (screen size) plus `B item5` ink lines.

# Probe result 25 (v0.29 run) / v0.30

- The layout manager is the plugin's own `com.kashi.ios.IosLayout` (adapter MainPanelAdapter, 6 items, vertical, no reverse/stackFromEnd). The first Space has LayoutParams MATCH_PARENT x MATCH_PARENT, so the 2047px spacer is by design: the list is meant to sit scrolled below it.
- Collapsing the Space to 120px changed only the Space; the other items stayed at y=2064.. (IosLayout positions them itself). render5 was blank.

v0.30: no spacer hack. Logs scroll offset/range/extent, scrolls the recycler to the end (render5) and to position 1 (render6), logs child tops after each.

# Probe result 26 (v0.30 run) / v0.31

- scrollBy/scrollToPosition did nothing (range=extent=2047, scrollY stays 0): the list is not scrollable, so the full-screen Space is not a scroll offset.
- Decompiled MIUISystemUIPlugin.apk (classes.dex / classes6.dex): `HeaderSpaceController.HeaderSpaceViewHolder.updateHeight()` sets the first Space's height to `MainPanelHeaderController.getLayoutParams().height`. That field starts as `FrameLayout.LayoutParams(-1, -1)` (MATCH_PARENT, hence 2047). The plugin hands the host a `Consumer<FrameLayout.LayoutParams>` through `ControlCenterHeader.setLayoutParams(...)`; the host is expected to call it with the real header params, after which the plugin calls `MainPanelContentDistributor.updateHeaderSpaceHeight()`. Our ControlCenterHeader is a no-op proxy, so the consumer is never called.
- `com.kashi.ios.IosLayout` extends `ModsCenter.NewGridLayoutManager` (modded plugin); in the normal (non-iOS) mode it behaves as the standard grid manager.

v0.31: PluginDependency captures that Consumer; Stage4 calls `PluginDependency.applyHeader(302)` after getControlCenterContent and again after showPanel (302 = height of the empty header FrameLayout seen in the tree).

# Probe result 27 (v0.31 run) / v0.32

- `HEADER consumer captured` and `applied header height 302` both logged; the first Space is now 825x302.
- The other items did not move (MediaPlayerPanel still @17,2064): the grid layout manager did not run a new layout pass after the Space's height changed. render5/6 are identical to v0.30's.

v0.32: tries forceLayout, LayoutManager.requestLayout, adapter.notifyDataSetChanged, setLayoutManager re-attach and notifyItemChanged(0) in turn, logging item tops after each, then draws render5 and render6.

# Probe result 28 (v0.32 run) / v0.33

- None of forceLayout, LayoutManager.requestLayout, notifyDataSetChanged, setLayoutManager and notifyItemChanged(0) moved the items (tops stay 0,2064,2477,2890,3322,3389); render5/6 blank.
- `ModsCenter.NewGridLayoutManager` (superclass of IosLayout, a modded manager) keeps `mItemTops`/`mHeights` caches and only runs `rebuild()` when its style or orientation changes (`styleChanged()`), so tops computed while the Space was MATCH_PARENT survive later height changes. Hypothesis: the first layout happens before our header height arrives.

v0.33: PluginDependency calls `applyHeader(302)` inside the proxy right when `ControlCenterHeader.setLayoutParams(consumer)` is invoked (log line `HEADER early apply`). The later applications stay as a fallback.

# Probe result 29 (v0.33 run) / v0.34

- `HEADER consumer captured` + `HEADER early apply: applied header height 302` logged, Space 825x302 from the first tree on, yet MediaPlayerPanel is still @17,2064 (tops 0,2064,2477,2890,3322,3389). The "stale cache from the MATCH_PARENT spacer" hypothesis is wrong: 2064 is not derived from the Space height.
- Remaining ideas: the (modded) layout manager places these items on a later page/offset (2047 = recycler height + 17 margin); or hand-driven layout of a detached view is not representative.

v0.34: logs the int/boolean/int[] fields of IosLayout/NewGridLayoutManager (`B lm.*`), recycler padding/decoration count, and, if `hypercc_window` exists in the files dir, adds the content view to a real TYPE_STATUS_BAR_PANEL window for 12 s (log of the attached layout at +3 s, `B overlayitem` lines). The view is removed afterwards.

# Probe result 30 (v0.34 run) / v0.35

- `B lm.IosLayout: mAvail=825 mBand=106 mBorders=[0,206,413,619,825] mContent=2047 mHeader=302 mRows=8 mPages=1 mPagerOn=false mPastEnd=false` while `B lm.NewGridLayoutManager: mAvail=0 mCols=0 mItemTops=[] mUnit=0`: the stock grid manager never ran, the modded iOS page layout did all the work.
- Overlay (real TYPE_STATUS_BAR_PANEL window) attached fine: 1080x2157, items at tops 0,2174,2587,3000,3432,3499. 2174 = window height 2157 + 17, so the offset is "recycler height + 17" (not a stale cache, not an artefact of the detached render). The first iOS page (the tile grid, which needs the QS host that is a no-op proxy here) is empty, and the media player / sliders live on the second page, below the screen. That is why nothing was visible when the overlay ran.
- Decompiled plugin: `MainPanelAdapter.<init>` always creates `com.kashi.ios.IosLayout` (no condition). `IosLayout.onLayoutChildren` runs `layoutPages` when `IosLayout.on()` is true and otherwise calls `NewGridLayoutManager.onLayoutChildren`. `on()` is an obfuscated opaque gate around `Ios.active()`, which is `mpagerFlag() && IosSig.ok()`; `IosSig.ok()` is true when `IosSig.sOk` is set or when an int Settings value (key built from encrypted strings) equals 1.

v0.35:
- `PluginPatches.iosGate` hooks `Ios.active()` and `IosLayout.on()` before the content view is created. It always logs the original result (`IOS gate: ... original=... IosSig.sOk=...`, first 6 calls). If the marker `hypercc_noios` exists in the files dir, both return false, so IosLayout falls back to the stock NewGridLayoutManager.
- The overlay root gets a 40% black background so a visible overlay with nothing in it is distinguishable from "no overlay".
- At +3 s the overlay also dumps the layout manager fields (`B overlay layoutManager fields:` followed by `B lm.*`), to see whether NewGridLayoutManager ran (mAvail > 0, mItemTops filled).
- Expected with `hypercc_noios`: MediaPlayerPanel near y=320 (302 header + margin). If it is still at height+17, the offset comes from NewGridLayoutManager itself and the `B overlay lm` dump says which field drives it.

# Probe result 31 (v0.35 run) / v0.36

- With `hypercc_noios`: `Ios.active()` original=true (IosSig.sOk=true) and was forced false. IosLayout stays at all zeros, NewGridLayoutManager runs (mAvail=825 mCols=4 mItemTops=[0,302,302,302,715,818]). Items: Space 825x302, MediaPlayerPanel @17,319 379x379, two ToggleSliderView @430,319 and @636,319 (172x379), footer @0,751. The y=2064 offset came from IosLayout's iOS page layout. Renders now have 12% ink (before: 0%).
- The user's screenshot (06:12:34, 4 s after the run stamp 06:12:30) showed only the home screen: the 12 s overlay most likely had not started yet. The log has no timestamps for the overlay.

v0.36: overlay stays 40 s; overlay lines carry `t=` epoch millis.

# Probe result 32 (v0.36 run) / v0.37

- v0.36 run (stamp 20261221-061652): overlay added 06:17:00 and removed ~40 s later; render4 shows the correct stock layout (media player, brightness and volume sliders, Edit). The user saw no dimming on screen during the overlay. The `dumpsys window` taken from Termux did not mention HyperCCProbe (it may have been taken after the overlay was removed; the same run log was sent again).

v0.37: overlay diagnostics inside SystemUI (isShown, window visibility, ViewRootImpl surface/added state, `dumpsys window windows` filtered for HyperCCProbe, logged at +3 s). Marker `hypercc_apptype` switches the overlay window type from TYPE_STATUS_BAR_PANEL (2014) to TYPE_APPLICATION_OVERLAY (2038).

# Probe result 33 (v0.37 runs) / v0.38

- Both window types (STATUS_BAR_PANEL 2014 and APPLICATION_OVERLAY 2038) behave the same: the window is registered (`Window #4 HyperCCProbe`, owner uid 1000) but `mViewVisibility=0x8`, `mHasSurface=false`, `mDrawState=NO_SURFACE`, `isVisible=false`. `ViewRootImpl`: `mAppVisible=true`, `mSurface` invalid, `windowVisibility=8`.
- The overlay tree at +3 s shows the content root `ControlCenterWindowViewImpl vis=8` (GONE); before `addView` it was vis=0. So the plugin hides its own root while attaching (the window is never shown, hence no dimming and no panel). Not a window-type problem.

v0.38: after addView the root is forced to VISIBLE with alpha 1 at +50/400/1000/2000/2800 ms; each time it was not already visible is logged (`B overlay force visible`).

# Probe result 34 (v0.38 run) / v0.39 "live"

- v0.38 works: after `addView` the root is forced VISIBLE and the panel shows over home (screenshot 06:28:24): media card, brightness and volume sliders, Edit. `B overlay force visible: root vis=8 -> VISIBLE`, `isShown=true`, `windowVisibility=0`, `mHasSurface=true`. SystemUI stayed alive.
- Sliders are empty (white): `SeekBar.setProgressDrawable` -> `SeekBarBackGroundShapeDrawable.startUnPressedAnim` -> `AnimationHandler.isCurrentThread` -> `getProvider` loads `FrameCallbackProvider33` -> `NoClassDefFoundError Choreographer$VsyncCallback` (MAINGUARD swallowed #1). The drawable setup is aborted, so no progress layer.
- No tile grid: `MiuiQSHost` was a no-op proxy (`getTiles` -> empty list).
- The panel was only a test overlay (marker `hypercc_window`, 40 s, no gesture).

v0.39:
- `PluginPatches.patchAnimationProvider`: hooks `getProvider` / `recreateProvider` of both bundled `AnimationHandler` copies (`miuix.animation.physics`, `miuix.overscroller.internal.dynamicanimation.animation`) and installs `FrameCallbackProvider16` (plain `Choreographer.FrameCallback`). No API 33 class is touched, animations really tick. The old "skip postFrameCallback" patch only runs if this one fails.
- `PluginDependency.qsHostBridge`: `MiuiQSHost` is now a proxy that delegates every call (`getTiles`, `addCallback`, `removeCallback`, `createTile`, `changeTiles`, `indexOf`, `getQsStockTiles`, `getQsDefaultTiles`) to SystemUI's own `QSTileHost` (found through `SystemUIApplication.getComponent(StatusBar)` and the StatusBar field of type `QSTileHost`). `QSHost.Callback.onTilesChanged` is forwarded to the plugin's callback of the same name. Log lines `QSHOST ...`.
- `Live` (marker `hypercc_live`): the plugin is kept alive (no onDestroy). Swipe down on the right half of the status bar (thin transparent `TYPE_STATUS_BAR_PANEL` trigger window), or `touch hypercc_open`, adds the content view to a real window and calls `showPanel(true,true)`. Back key, plugin COLLAPSED, or `touch hypercc_hide` close it. `hypercc_notrigger` disables the trigger window. Stock grid layout is used (iOS pager off) unless `hypercc_ios` exists.
- Crash-loop guard for live mode: `hypercc_live_inflight` is written before start and cleared after 20 s of survival; if it is still there at the next start, live is skipped once.
- Pass 1 of the class scan is skipped in live mode (faster start).
- Not compiled locally (no Android SDK offline); CI compiles it.

# v0.39.2: CI build fix (javac 17 crash)

- The v0.39 / v0.39.1 CI build died with `NullPointerException ... TransTypes.visitMethodDef` inside javac 17.0.21. No source error was printed because the crash happens in the desugar phase, after all diagnostics (the `-XDshould-stop.ifError=FLOW` flag of v0.39.1 is already javac's default, so it did nothing and is removed).
- Reproduced locally with Temurin 17 + the real `android.jar` (API 34, sorted source order like Gradle) and bisected: `Live.java` triggered it. Cause: `host-shims` defines a top-level `android.app.KeyguardManager$KeyguardLockedStateListener` (placeholder for the API 35 nested type). Naming `android.app.KeyguardManager` in source makes javac complete the real class and collide with that `$` name. v0.38 never named `KeyguardManager`, so it was fine.
- Fix: `Live.keyguardBlocksOpen()` reads `isKeyguardLocked` by reflection and never names the type. The delayed work in `Live.show()` also moved from anonymous Runnables into a small named `Task` class (behaviour unchanged).
- Verified: whole module (all four source roots) compiles with javac 17.0.13 and javac 21 against the real android.jar, the same way that crashed before. The Gradle/AGP build itself was not run (no network for it); CI does that.

# Probe result 35 (v0.39.1 run, first live run) / v0.39.3

- CI build OK, plugin attaches in live mode, panel shows (`LIVE report: view 1080x2157 vis=0 attached=true`).
- Sliders are filled now: `LIVE slider VerticalSeekBar progress=0/100`, `progress=2000/15000` (the FrameCallbackProvider16 patch works).
- SystemUI then died: `UNCAUGHT on thread "main": AbstractMethodError: VolumeDialogController$Callbacks.onVolumeChanged(int, boolean)`. The plugin got the real `VolumeDialogControllerImpl` from `Dependency.get` and registered its own callbacks; the host (MIUI 12) calls callback methods the plugin's callback does not implement. Same family earlier: `StreamState.name` NoSuchFieldError, `onShowRequested(int,boolean,int)` AbstractMethodError.
- Tiles still empty: `QSHOST lookup failed: NoSuchMethodException Application.getComponent(Class)` (not a public method on this host).
- Not fixed yet (swallowed, visible in log): `BackgroundBlurDrawable` missing (no blur), `Context.createContextAsUser` missing (device controls panel), `DeviceCenterEntryController` needs `addKeyguardLockedStateListener` (API 33).

v0.39.3:
- `PluginDependency.get`: `VolumeDialogController` is ISOLATED: the plugin gets a no-op proxy instead of the real host object (set `ISOLATED` to add more such interfaces). Volume column will not follow the real volume until a proper adapter exists.
- `findQsHost`: tries declared (non-public) `getComponent` up the class hierarchy, `Dependency.get(StatusBar)`, and the SystemUI service array; then scans fields (2 levels) for a `QSTileHost`. The log line `QSHOST QSTileHost = ...` or `QSHOST no QSTileHost found; roots=N ...` says what happened.
- Probe VERSION string is now 0.39.3 (the header said 0.39.1 before although the build was newer).

# Probe result 36 (v0.39.3 run) / v0.39.4

- The volume crash is gone (no `AbstractMethodError`), but the run ended before the panel was opened: SystemUI died earlier on `UNCAUGHT on thread "ConnectivityThread": NoSuchMethodError Network.getNetId()` in `SecurityController$networkCallback$1.onLost`. Only `onAvailable` of that callback had a guard.
- v0.39.4: also guard `onLost`, `onCapabilitiesChanged`, `onLinkPropertiesChanged`, `onLosing` of that callback (a guard that cannot find its method just logs `guard failed`).
- Still untested: the `ISOLATED` volume proxy and the new `QSHOST` lookup with the panel opened (needs a run that survives to `LIVE show`).

# Probe result 37 (v0.39.4 run, panel visible but not touchable) / v0.39.5

- User report: the panel is drawn but taps do nothing. Earlier log lines show `getExpandState` stuck at `EXPANDING` and never reaching `EXPANDED`; the plugin probably ignores touches while it believes an expand animation is running (the host normally drives the expand controller, here nothing does).
- Not verified on the phone: the plugin APK is not in this repo, so the cause could not be confirmed offline. v0.39.5 therefore both tries fixes and logs what is needed to find the real one.
- v0.39.5 (`Live`):
  - The plugin view now sits inside `LiveRoot` (a FrameLayout used as the window root). `LIVE touch act=.. handled=.. state=..` lists the first 14 touches. If the plugin view does not handle a gesture, the events are passed to `content.handleExternalTouchEvent` (`LIVE touch fallback ...`). Marker `hypercc_nofallback` turns this off.
  - Window flag `FLAG_KEEP_SCREEN_ON` while the panel is open (screen no longer dims during the test).
  - `LIVE state t+: ...` at +0.3/0.9/1.8/2.8/5 s with ExpandHeight/ExpandThresh/Visible/Appearance from `getExpandController()`.
  - If the state is still `EXPANDING` at +1.6 s, `showPanel(false,true)` is called once (marker `hypercc_noforce` disables it). Marker `hypercc_noanim` makes the first call non-animated.
  - At +3.5 s: `LIVE obj content ...` / `LIVE obj expandController ...` (field values) and `LIVE tree ...` (top 3 levels of the view tree with visibility, alpha, enabled, clickable).
- Compiles with javac 21 (`-source 17`) against android.jar API 34; Gradle/AGP and the phone were not run.

# Probe result 38 (v0.39.5 run, first run with the panel really open) / v0.39.6

- Earlier screenshots of a "panel" (11:57) were the stock MIUI 12 control center, not ours: live mode was off in that run.
- Live run `120233`: `LIVE show #1` works. Touches reach the plugin (`handled=true`), but the state never leaves `EXPANDING`: `expansion=0.0876`, `BlurRatio` 0.089 -> 1.0, `ExpandHeight=ExpandThresh=200`, rows `a=0.0` with negative `translationY` (tree dump), so nothing visible reacts.
- Cause: `MAINGUARD swallowed #1: NoClassDefFoundError BackgroundBlurDrawable` at `BlurController.setBlurRatio` <- `BlurController$animListener$1.onUpdate` <- `miuix.animation ... AnimManager.onUpdate`. The exception aborts the Folme animation frame, so the expand animation (expansion -> 1) never completes. `showPanel(false,true)` (retry) fails at the same place (`BlurController.showBlur`).
- Other findings (not fixed): `MiuiQSHost` and the other plugin dependencies fall back to no-op proxies (`QSHOST no QSTileHost found; roots=0`, no `getComponent`/`getServices`); `createContextAsUser` still missing for device controls (swallowed).
- v0.39.6: `PluginPatches.patchBlur` hooks all methods of `miui.systemui.controlcenter.windowview.BlurController` and swallows `LinkageError`s (returns the default value for primitives), logging `BLURGUARD swallowed #n` (first 4). No blur is drawn. Live dump now also lists expand-controller method names and the fields of `expansionAnimator`.
- Not compiled with Gradle and not run on the phone (javac only).

# Probe result 39 (v0.39.11 run, panel drawn with real tiles) / v0.39.12

- Commits v0.39.7 - v0.39.10 (see git log): rounded slider corners, `QSTileHost` found via `TunerService`, real tiles wrapped for the plugin, plugin-side `QSTile.State`, remaining state fields.
- v0.39.11 works: `PATCH tile views: skipped a11y methods=1 guarded=2`, no more `NoClassDefFoundError ACTION_PRESS_AND_HOLD`. `LIVE list MainPanelRecyclerView items=31 children=31`; tree shows `MediaPlayerPanel 379x379`, two `ToggleSliderView 172x379`, `QSTileItemView 206x206` (before: everything 0x0). `QSHOST getTiles` returns 26 real tiles. Screenshots 13:11:18 / 13:11:38 show icons, active/inactive colours, media card and both sliders.
- Closing works: a swipe up (`touches=14`) ends in `LIVE closed by plugin (COLLAPSED)`, and the panel can be reopened with the swipe trigger (`LIVE show #2`).
- Still not working (all swallowed, no crash):
  - Sliders are not connected: `BrightnessControllerBase` and `VolumeDialogController` are no-op proxies, so `progress=0/100` and `1000/15000` do not follow the real values and moving them changes nothing.
  - No blur (`BLURGUARD ... BackgroundBlurDrawable`); the fixed 0x66000000 scrim is used instead.
  - `DeviceCenterEntryController` and `DeviceControlsEntryController` die in `onCreate` (`KeyguardManager.addKeyguardLockedStateListener`, API 33); `DeviceControlPanelController` needs `Context.createContextAsUser(UserHandle,int)` (API 30); `SecurityController$networkCallback$1` needs `Network.getNetId()`.
  - `FWM` / `STUBCHK` lists unchanged (7 missing framework classes, 82 stub problems).
- The header of the report printed `v0.39.6` because `Probe.VERSION` had not been bumped since v0.39.6; it is now in step with `versionName`.

v0.39.12 (`Live`):
- `SYNC` task (every 1 s while the panel is open): finds the two `ToggleSliderView` bars (order: brightness, volume), wraps each `SeekBar`'s own `OnSeekBarChangeListener` (read from `mOnSeekBarChangeListener`, called first) and, for user drags only, writes `Settings.System.SCREEN_BRIGHTNESS` (1..255) or calls `AudioManager.setStreamVolume(STREAM_MUSIC, ..., 0)`. The same task copies the system value back into the bars (not while dragging).
- Log lines: `SLIDERS bar N <class> progress=..`, `SLIDERS bar N original listener=..`, `SLIDERS brightness -> v/255`, `SLIDERS media volume -> v/max`, `SLIDERS ... FAILED` (first 6 only).
- Not verified on the phone. Compiled with javac 17 against android.jar API 29 (all source roots); Gradle/AGP is run by CI.

# Probe result 40 (v0.39.12 run, brightness works, SystemUI ANR) / v0.39.13

- Brightness slider works (screen dims when dragged, screenshot 13:19:26). Then Android shows "System UI isn't responding" (ANR dialog); after OK/restart a new run (`run=20261221-131941`) started, so the uploaded `probe_latest.txt` is that fresh run (ends in the startup part) and has no `SLIDERS` lines. The log of the run that ANR'd is `hypercc_probe_20261221-131901.txt`.
- Suspect (not proven): v0.39.12 wrote `Settings.System.SCREEN_BRIGHTNESS` / `AudioManager.setStreamVolume` on the main thread for every `onProgressChanged` of a drag, and SystemUI's own observers run on that same thread.

v0.39.13:
- `Live`: slider writes go to one `hypercc-slider` HandlerThread, coalesced (latest value wins, 80 ms); the main thread only computes the target. Sync from the system is suppressed for 1.5 s after the last user change (no flicker back). Log: `SLIDERS brightness -> v/255 (worker)`.
- `Live.MainWatch`: daemon thread pings the main looper every second; when the ack is older than 2.5 s it logs `MAINWATCH main thread stuck for N ms` plus 24 frames of the main thread stack (max 6 dumps). If the ANR returns, this names the blocking call.
- `Probe.line` is synchronized and `write` uses a snapshot, because lines now come from several threads.
- Compiled with javac 17 against API 29; not run on the phone.

# Probe result 41 (v0.39.13 run, no ANR but sliders broken) / v0.39.14

- Cause of the v0.39.12 ANR found by `MAINWATCH` (`main thread stuck for 3041 ms`): infinite recursion `Live$BarListener.onProgressChanged` -> `VerticalSeekBar$1.onProgressChanged` -> `Live$BarListener.onProgressChanged` ... ending in `StackOverflowError: stack size 8192KB` (`SLIDERS plugin listener FAILED` x10). `SLIDERS bar N original listener=VerticalSeekBar$1`: that is the listener VerticalSeekBar installs on itself; it forwards to the listener set last, which after `setOnSeekBarChangeListener(ours)` was ours, which called `$1` again. v0.39.13's worker thread did not touch this, so it still looped (no ANR only because the main-thread stall stayed under the ANR limit) and the plugin never got a clean progress change, so the sliders did not follow the finger.
- Initial sync works: `SLIDERS bar 0 ... progress=0/100` becomes `100/100` (system brightness), `LIVE slider ... 100/100` and `1000/15000` in the reports.
- Everything else in the run is unchanged (tiles, media card, swipe open/close; one open ended with `ExpandHeight=0` after the broken sliders).

v0.39.14 (`Live`):
- The plugin's `OnSeekBarChangeListener` is no longer touched. A 100 ms tick compares each bar's `getProgress()` with the last value seen; a change we did not cause is a user change and goes to the throttled worker (`applySlider`). Every 10th tick the system value is copied into the bars (`seen[]` is updated so that is not taken for a user change; suppressed for 1.5 s after the last user change and while the bar `isPressed()`).
- Log lines: `SLIDERS bar N ... (watched, listener untouched)`, `SLIDERS brightness -> v/255 (worker)`, `SLIDERS media volume -> v/max (worker)`.
- Compiled with javac 17 against API 29; not run on the phone.
