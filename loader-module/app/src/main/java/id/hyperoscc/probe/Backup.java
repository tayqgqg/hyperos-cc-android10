package id.hyperoscc.probe;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class Backup {
    static final String DIR = "/data/user_de/0/com.android.systemui/files/";
    static final String[] FILES = {"blur", "header", "header_status", "header_host", "iosicons", "iosvolume", "jiggle", "nocascade", "openstyle", "nopill", "powermenu", "press", "tiles", "group", "group_init", "nogroup", "small", "battery16", "quiet", "editpress", "notilefix"};
    static long armed;
    static View sheet;

    static void browse(final Context context, final File file, final boolean z) {
        close();
        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(1);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(-14935010);
        gradientDrawable.setCornerRadius(60.0f);
        linearLayout.setBackground(gradientDrawable);
        line(context, linearLayout, (z ? "Simpan setelan di:\n" : "Pilih file cadangan:\n") + file.getPath(), -7434605, null);
        final TextView line = line(context, linearLayout, z ? "✓ Simpan di sini" : "", -16087809, null);
        if (z) {
            line.setOnClickListener(new View.OnClickListener() {
                boolean done;

                @Override
                public void onClick(View view) {
                    if (this.done) {
                        return;
                    }
                    try {
                        line.setText("Tersimpan: " + Backup.save(context, file));
                        this.done = true;
                    } catch (Exception e) {
                        line.setText("Gagal menyimpan di folder ini");
                        Log.e("HyperCC", "export", e);
                    }
                }
            });
        }
        LinearLayout linearLayout2 = new LinearLayout(context);
        linearLayout2.setOrientation(1);
        if (!file.equals(Environment.getExternalStorageDirectory())) {
            line(context, linearLayout2, "⬆ Folder sebelumnya", -1, new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    Backup.browse(context, file.getParentFile(), z);
                }
            });
        }
        File[] listFiles = file.listFiles();
        if (listFiles == null) {
            listFiles = new File[0];
        }
        Arrays.sort(listFiles);
        for (final File file2 : listFiles) {
            if (file2.isDirectory()) {
                line(context, linearLayout2, "📁 " + file2.getName(), -1, new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        Backup.browse(context, file2, z);
                    }
                });
            } else if (!z && file2.getName().endsWith(".json")) {
                line(context, linearLayout2, file2.getName(), -13577896, new View.OnClickListener() {
                    boolean armed;

                    @Override
                    public void onClick(View view) {
                        if (!this.armed) {
                            this.armed = true;
                            line.setText("Ketuk file sekali lagi untuk mengimpor");
                            return;
                        }
                        this.armed = false;
                        try {
                            Backup.load(context, file2);
                            line.setText("Berhasil, SystemUI dimulai ulang…");
                            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    Process.killProcess(Process.myPid());
                                }
                            }, 2000L);
                        } catch (Exception e) {
                            line.setText("Gagal: file rusak atau bukan cadangan HyperCC");
                            Log.e("HyperCC", "import", e);
                        }
                    }
                });
            }
        }
        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(linearLayout2);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        line(context, linearLayout, "Tutup", -47814, new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Backup.close();
            }
        });
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(-1, (int) (context.getResources().getDisplayMetrics().heightPixels * 0.7f), 2014, 16777224, -3);
        layoutParams.gravity = 80;
        ((WindowManager) context.getSystemService("window")).addView(linearLayout, layoutParams);
        sheet = linearLayout;
    }

    static byte[] bytes(File file) throws IOException {
        FileInputStream fileInputStream = new FileInputStream(file);
        try {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            byte[] bArr = new byte[4096];
            while (true) {
                int read = fileInputStream.read(bArr);
                if (read <= 0) {
                    return byteArrayOutputStream.toByteArray();
                }
                byteArrayOutputStream.write(bArr, 0, read);
            }
        } finally {
            fileInputStream.close();
        }
    }

    static void close() {
        if (sheet == null) {
            return;
        }
        try {
            ((WindowManager) sheet.getContext().getSystemService("window")).removeView(sheet);
        } catch (Throwable th) {
        }
        sheet = null;
    }

    public static void exportPick(Context context) {
        browse(context, Environment.getExternalStorageDirectory(), true);
    }

    public static void importPick(Context context) {
        browse(context, Environment.getExternalStorageDirectory(), false);
    }

    static TextView line(Context context, LinearLayout linearLayout, String str, int i, View.OnClickListener onClickListener) {
        TextView textView = new TextView(context);
        textView.setText(str);
        textView.setTextSize(16.0f);
        textView.setTextColor(i);
        int round = Math.round(14.0f * context.getResources().getDisplayMetrics().density);
        textView.setPadding(round, round, round, round);
        textView.setOnClickListener(onClickListener);
        linearLayout.addView(textView);
        return textView;
    }

    static void load(Context context, File file) throws Exception {
        JSONObject jSONObject = new JSONObject(new String(bytes(file), "UTF-8"));
        if (jSONObject.getInt("hypercc") != 2) {
            throw new IOException("format");
        }
        JSONObject jSONObject2 = jSONObject.getJSONObject("files");
        JSONObject jSONObject3 = jSONObject.getJSONObject("pill");
        HashMap hashMap = new HashMap();
        for (String str : FILES) {
            if (jSONObject2.has(str)) {
                hashMap.put(str, Base64.decode(jSONObject2.getString(str), 2));
            }
        }
        SharedPreferences.Editor clear = pill(context).edit().clear();
        Iterator<String> keys = jSONObject3.keys();
        while (keys.hasNext()) {
            String next = keys.next();
            JSONArray jSONArray = jSONObject3.getJSONArray(next);
            String string = jSONArray.getString(0);
            if (string.equals("i")) {
                clear.putInt(next, jSONArray.getInt(1));
            } else if (string.equals("b")) {
                clear.putBoolean(next, jSONArray.getBoolean(1));
            } else if (string.equals("f")) {
                clear.putFloat(next, (float) jSONArray.getDouble(1));
            } else if (string.equals("l")) {
                clear.putLong(next, jSONArray.getLong(1));
            } else if (string.equals("a")) {
                HashSet hashSet = new HashSet();
                for (int i = 0; i < jSONArray.getJSONArray(1).length(); i++) {
                    hashSet.add(jSONArray.getJSONArray(1).getString(i));
                }
                clear.putStringSet(next, hashSet);
            } else {
                clear.putString(next, jSONArray.getString(1));
            }
        }
        if (jSONObject.has("tiles")) {
            tiles(context, jSONObject.getString("tiles"));
        }
        for (String str2 : FILES) {
            File file2 = new File("/data/user_de/0/com.android.systemui/files/hypercc_" + str2);
            if (hashMap.containsKey(str2)) {
                put(file2, (byte[]) hashMap.get(str2));
            } else if (file2.exists() && !file2.delete()) {
                throw new IOException("delete " + str2);
            }
        }
        if (!clear.commit()) {
            throw new IOException("prefs");
        }
    }

    static SharedPreferences pill(Context context) {
        return context.createDeviceProtectedStorageContext().getSharedPreferences("hypercc_pill", 0);
    }

    static void put(File file, byte[] bArr) throws IOException {
        FileOutputStream fileOutputStream = new FileOutputStream(file);
        try {
            fileOutputStream.write(bArr);
            fileOutputStream.getFD().sync();
        } finally {
            fileOutputStream.close();
        }
    }

    public static void reset(Context context, TextView textView) {
        long uptimeMillis = SystemClock.uptimeMillis();
        if (armed == 0 || uptimeMillis - armed > 5000) {
            armed = uptimeMillis;
            textView.setText("Ketuk lagi");
            return;
        }
        armed = 0L;
        try {
            save(context, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
            List<String> arrayList = new ArrayList<>();
            for (String str : new String[]{"miui_quick_settings_tiles", "quick_settings_tiles"}) {
                int identifier = context.getResources().getIdentifier(str, "string", "com.android.systemui");
                if (identifier != 0 && arrayList.isEmpty()) {
                    arrayList = split(context.getString(identifier));
                }
            }
            if (arrayList.isEmpty()) {
                throw new IOException("no default tiles");
            }
            StringBuilder sb = new StringBuilder();
            Iterator<String> it = arrayList.iterator();
            while (it.hasNext()) {
                sb.append(it.next()).append(',');
            }
            tiles(context, sb.toString());
            for (String str2 : FILES) {
                File file = new File("/data/user_de/0/com.android.systemui/files/hypercc_" + str2);
                if (file.exists() && !file.delete()) {
                    throw new IOException("delete " + str2);
                }
            }
            if (!pill(context).edit().clear().commit()) {
                throw new IOException("prefs");
            }
            textView.setText("Selesai, memulai ulang…");
            restart();
        } catch (Exception e) {
            textView.setText("Gagal");
            Log.e("HyperCC", "reset", e);
        }
    }

    static void restart() {
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                Process.killProcess(Process.myPid());
            }
        }, 2000L);
    }

    static String save(Context context, File file) throws Exception {
        JSONObject jSONObject = new JSONObject();
        for (String str : FILES) {
            File file2 = new File("/data/user_de/0/com.android.systemui/files/hypercc_" + str);
            if (file2.exists()) {
                jSONObject.put(str, Base64.encodeToString(bytes(file2), 2));
            }
        }
        JSONObject jSONObject2 = new JSONObject();
        for (Map.Entry<String, ?> entry : pill(context).getAll().entrySet()) {
            Object value = entry.getValue();
            String str2 = value instanceof Integer ? "i" : value instanceof Boolean ? "b" : value instanceof Float ? "f" : value instanceof Long ? "l" : value instanceof Set ? "a" : "s";
            String key = entry.getKey();
            JSONArray put = new JSONArray().put(str2);
            if (value instanceof Set) {
                value = new JSONArray((Collection) value);
            }
            jSONObject2.put(key, put.put(value));
        }
        JSONObject put2 = new JSONObject().put("hypercc", 2).put("files", jSONObject).put("pill", jSONObject2);
        String string = Settings.Secure.getString(context.getContentResolver(), "sysui_qs_tiles");
        if (string != null) {
            put2.put("tiles", string);
        }
        String str3 = "hypercc_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".json";
        put(new File(file, str3), put2.toString(1).getBytes("UTF-8"));
        return str3;
    }

    static List<String> split(String str) {
        ArrayList arrayList = new ArrayList();
        if (str != null) {
            for (String str2 : str.split(",")) {
                if (str2.length() > 0) {
                    arrayList.add(str2);
                }
            }
        }
        return arrayList;
    }

    static void tiles(Context context, String str) throws Exception {
        String string = Settings.Secure.getString(context.getContentResolver(), "sysui_qs_tiles");
        Method declaredMethod = Class.forName("id.hyperoscc.probe.Tiles").getDeclaredMethod("realHost", Context.class);
        declaredMethod.setAccessible(true);
        Object invoke = declaredMethod.invoke(null, context);
        for (Class<?> cls = invoke.getClass(); cls != null; cls = cls.getSuperclass()) {
            for (Method method : cls.getDeclaredMethods()) {
                if (method.getName().equals("changeTiles") && method.getParameterTypes().length == 2) {
                    method.setAccessible(true);
                    method.invoke(invoke, split(string), split(str));
                    return;
                }
            }
        }
        throw new NoSuchMethodException("changeTiles");
    }
}
