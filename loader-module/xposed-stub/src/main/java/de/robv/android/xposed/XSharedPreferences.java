package de.robv.android.xposed;
public final class XSharedPreferences implements android.content.SharedPreferences {
    public XSharedPreferences(String packageName, String prefFileName) {}
    public boolean makeWorldReadable() { return false; }
    public void reload() {}
}
