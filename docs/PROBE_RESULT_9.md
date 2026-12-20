# Probe v0.7 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.8

## Hasil v0.7
- Pass 1 (tanpa stub): 699/1087 kelas termuat. Pass 2 (dengan host-interfaces lewat bridge): **1087/1087**, tidak ada kelas eksternal yang hilang.
- `MiuiControlCenter` termuat dan terinstansiasi (bagian A OK); resource plugin terbaca (14 tipe resource, cookie=12).
- Kelas framework: 7 dari 24 tidak ada (sudah ada shim sejak v0.7). Anggota hilang pada kelas yang **sudah ada**: 12
  - `miui.util.HapticFeedbackUtil`: 11 (6 method tidak ada; 5 overload bertipe `android.os.VibrationAttributes`, kelas itu tidak ada di Android 10)
  - `miui.util.TypefaceUtils.getContext()`: 1
- Bagian B tidak jalan: sentinel `hypercc_inflight` sisa percobaan lama (`previous attempt did not finish`).
- Laporan lama hilang karena setiap run menimpa `hypercc_probe.txt`.

## v0.8
1. **Sentinel** berisi versi probe + waktu. Sentinel dari versi lain dihapus otomatis dan bagian B dijalankan; sentinel dari v0.8 sendiri tetap memblokir (pengaman crash-loop). Laporan mencetak isi dan umur sentinel (`sentinel found: ...`).
2. **Override** (`host-overrides/`, `OverrideLoader`): loader child-first untuk `miui.util.HapticFeedbackUtil` dan `miui.util.TypefaceUtils`, hanya terlihat oleh plugin. Method mendelegasikan lewat refleksi ke kelas asli bila ada, selain itu `false`.
   Yang belum tertangani: 5 overload `VibrationAttributes` (akan `NoSuchMethodError` hanya jika dipanggil). Asumsi belum teruji: `TypefaceUtils.getContext()` bersifat static.
   Baris laporan baru: `FWO ...` dan `FWO members checked ...` (hasil pemeriksaan override terhadap rujukan plugin; 5 masalah `param type missing` diharapkan).
3. **Laporan** disimpan per run: `hypercc_probe_<yyyyMMdd-HHmmss>.txt` (6 terbaru disimpan) dan `hypercc_probe.txt` = salinan terbaru.

Belum dikompilasi di sini (tidak ada javac/Android SDK); CI `probe-apk` yang pertama kali menguji.

## Hasil run v0.8 dan v0.9
- Run `214536`: berhenti tepat setelah `part B: onCreate on main thread (sentinel set)`; tidak ada tombstone/ANR, logcat tidak bisa dibaca lewat Termux su. Baris setelah itu hanya ada di memori (laporan baru ditulis di akhir), jadi tidak diketahui sejauh mana `onCreate` berjalan.
- v0.9: setiap baris bagian B langsung ditulis ke disk, ada `B calling onCreate`, dan exception yang tidak tertangkap dicatat (`UNCAUGHT on thread ...`) sebelum SystemUI mati.

## Vector log 21:45 (v0.8) dan v0.10
- Proses SystemUI (pid 31327) mati dalam <0,8 s setelah `part B: onCreate on main thread`, tanpa satu pun baris `B ...` dan tanpa `B FAILED` (try/catch Throwable tidak terpicu). Proses baru (pid 31496) muncul 21:45:38.99. Bukan exception Java biasa: kandidatnya crash native, `System.exit/killProcess` oleh plugin, atau exception di thread lain. dmesg tidak mencakup detik itu.
- v0.10: hook `Runtime.exit/halt` dan `Process.killProcess` (log stack sebelum mati) dan sampler stack main thread tiap 40 ms ke `hypercc_mainstack.txt` (6 sampel terakhir).

## Hasil v0.10 dan v0.11
- v0.10 menangkap penyebab crash: `NoSuchMethodError: No static method getInt(String,int)` pada `miuix.core.util.SystemProperties`
  (versi lama milik MiuiSystemUI) dipanggil dari `miuix.os.DeviceHelper.<clinit>` <- `DensityConfigManager.init` <-
  `AutoDensityControllerImpl.onCreate` <- `MiuiControlCenter.onCreate`. Plugin membawa miuix sendiri, tetapi loader parent-first mengambil kelas SystemUI.
  `DEATH CALL killProcess(own pid)` hanyalah penangan uncaught bawaan Android, bukan plugin.
- v0.11: `ChildFirstLoader` (kelas milik plugin menang atas kelas host; `java.`, `android.`, `com.android.systemui.plugins.` tetap parent-first).
  Risiko: kelas ganda lintas batas (mis. androidx) bisa memunculkan `ClassCastException`/`IllegalAccessError`; laporan berikutnya akan menunjukkan.

## Hasil v0.11 dan v0.12
- v0.11: SystemUI tidak lagi mati. `onCreate` plugin berjalan sampai `ControlCenterPluginInstance.onPluginConnected`, lalu
  `IllegalArgumentException: ... does not depend on interface ...StatusBarStateController` dari `PluginDependency.get`.
  Penyebab: `PluginDependency` milik SystemUI hanya melayani plugin yang terdaftar di PluginManager-nya sendiri; instance kita tidak terdaftar.
  Terbukti sebelum itu: Dagger (`DaggerPluginComponent`) dan `AutoDensityControllerImpl` berjalan dengan child-first loader.
- v0.12: override `com.android.systemui.plugins.PluginDependency` (host-overrides). Urutan: `Dependency.get(cls)` milik SystemUI, lalu proxy no-op yang mencatat
  tiap method yang dipanggil (hanya interface), lalu exception. Laporan memuat baris `deps: DEP ...` dan `deps: CALL ...`.

## Hasil v0.12 dan v0.13
- v0.12: dependency berjalan. `StatusBarStateController` dan `VolumeDialogController` dilayani `Dependency.get` milik SystemUI (impl asli);
  8 interface HyperOS (`MiuiQSHost`, `MiuiSecurityController`, `BrightnessControllerBase`, `ControlCenterHeader`, `ControlCenterSecondary`,
  `ShadeHeaderController`, `IUserTracker`, `PluginDumpManager`) tidak ada di host sehingga diberi proxy no-op. Belum ada panggilan ke proxy yang tercatat.
- Gagal di `BlurUtilsExt.updateResource`: `Resources$NotFoundException: Resource ID #0x7f070b3d` (dimen). Dugaan: sebagian kode plugin memakai resource SystemUI
  (lewat `applicationContext` / `createConfigurationContext` yang diteruskan ke base context).
- v0.13: `PluginContext.getApplicationContext()` mengembalikan dirinya, `createConfigurationContext`/`createDisplayContext` mempertahankan resource plugin;
  diagnostik `RES dimen entries ...` dan `RES id 0x7f070b3d: plugin=... sysui=...`; stack exception pertama 18 frame.

## Hasil v0.13 dan v0.14
- Diagnostik resource: id `0x7f070b3d` = `dimen/secondary_max_blur_radius` **ada** di resource plugin (142 entri dimen), **tidak ada** di SystemUI. Jadi `BlurUtilsExt` salah baca resource host; v0.13 memperbaikinya dan `onCreate` melewati titik itu.
- v0.13 mati: `ClassCastException: PluginContext cannot be cast to android.app.Application` di `com.xiaomi.onetrack.api.c.b` (OneTrack bawaan plugin, dari `EventTracker`).
  Penyebab: `getApplicationContext()` mengembalikan `this`. (Run 222620 hanya melaporkan "sentinel found": itu run kedua setelah SystemUI mati.)
- v0.14: `getApplicationContext()` mengembalikan `PluginApp extends Application` yang dibungkus `PluginContext` (resource plugin, `instanceof Application`).
