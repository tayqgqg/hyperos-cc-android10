# Probe result 18 (v0.22 run) / v0.23

v0.22 on device: SystemUI survived, one-shot marker removed, no crash loop.
- View tree built (ControlCenterWindowViewImpl, MainPanelRecyclerView with media/brightness/volume items) but every item has alpha 0 (collapsed) so render = 0% pixels.
- showPanel failed: IncompatibleClassChangeError on ShadeHeaderController.transitionTo$default. Kotlin default-arg bridge is invokestatic; the generated stub declared it as an abstract instance method.
- Main-thread stack shows time spent in the third-party com.kashi.ios.IosLayout measure (not an error).

v0.23:
- Stub `transitionTo$default` is now a static interface method.
- DexRefs.methods(): lists every plugin method reference into com.android.systemui.plugins.* and checks each against the stubs by reflection (STUBCHK lines: MISSING / static mismatch).
