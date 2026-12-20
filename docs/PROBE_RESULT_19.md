# Probe result 19 (v0.23 run) / v0.24

- STUBCHK: no problems in the 17 miui host interfaces. Remaining flagged refs are SystemUI's own A10 plugin classes (DetailAdapter, QSTile, QSIconView: missing methods, used by tile code) and classes unrelated to control center (dynamic island, focus notification, MiPlay).
- showPanel now runs; ExpandState = EXPANDING. It fails inflating layout/favorite_controls: miuix.core.util.WindowUtils.getScreenSize -> WindowManager.getMaximumWindowMetrics (API 30).
- mainstack: DeviceControlPanelController.onStartOnce -> Dagger ControlActionCoordinatorImpl.<init> (Kotlin non-null param check) - likely NPE next.
- render2 was skipped because the exception escaped.

v0.24: WindowUtils hook (Point/Rect fallback to display size on LinkageError), guard on every ControlCenterViewController.dispatch*, render2 always drawn even if showPanel throws.
