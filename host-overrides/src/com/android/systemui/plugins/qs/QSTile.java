package com.android.systemui.plugins.qs;

/**
 * v0.39.8: plugin-side view of QSTile. MIUI 12's interface lacks members the plugin calls (isConnected, ...), so the plugin
 * loader sees this one and PluginDependency wraps each real tile in a proxy. The nested types still come from the host.
 */
public interface QSTile {
    void addCallback(Callback c);
    void click();
    void destroy();
    Object getDetailAdapter();
    State getState();
    CharSequence getTileLabel();
    String getTileSpec();
    boolean isAvailable();
    boolean isConnected();
    void longClick();
    void refreshState();
    void removeCallback(Callback c);
    void removeCallbacks();
    void removeCallbacksByType(int type);
    void secondaryClick();
    void setDetailListening(boolean show);
    void setListening(Object client, boolean listening);
    void setTileSpec(String spec);
    void userSwitch(int user);

    // Callback, State and BooleanState are also plugin-side (OverrideLoader): MIUI 12's State has no iconSupplier.
    interface Callback { void onStateChanged(State state); }

    class State {
        public Icon icon;
        public java.util.function.Supplier<Icon> iconSupplier;
        public int state = 2;
        public CharSequence label;
        public CharSequence secondaryLabel;
        public CharSequence contentDescription;
        public CharSequence dualLabelContentDescription;
        public boolean disabledByPolicy;
        public boolean dualTarget;
        public boolean isTransient;
        public String expandedAccessibilityClassName;
        public SlashState slash;

        public State copy() {
            State s = this instanceof BooleanState ? new BooleanState() : new State();
            for (Class<?> k = getClass(); k != Object.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    try { f.set(s, f.get(this)); } catch (IllegalAccessException ignored) { }
                }
            }
            return s;
        }
    }

    class BooleanState extends State { public boolean value; }

    // Not overridden: these resolve to the host's classes.
    class Icon { }
    class SlashState { }
}
