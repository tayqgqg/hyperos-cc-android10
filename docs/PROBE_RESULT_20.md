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
