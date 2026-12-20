# Laporan kelayakan: control center HyperOS di SystemUI Android 10

Semua angka di bawah dihasilkan oleh `tools/run_audit.sh` dari dua APK yang diberikan (hasil mentah ada di `data/`).
Bagian bertanda **[ANALISIS]** adalah penalaran saya dan **belum diuji di perangkat**.

## 1. Dua APK yang dibandingkan

| | Host: `MiuiSystemUI.apk` | Plugin: `MIUISystemUIPlugin.apk` |
|---|---|---|
| Package | `com.android.systemui` | `miui.systemui.plugin` |
| Versi | 20191213 | 17.1.5.51.0 |
| minSdk / targetSdk | 29 / 29 (Android 10) | **34 / 35** (Android 14/15) |
| sharedUserId | `android.uid.system` | `android.uid.system` |
| Isi relevan | control center MIUI 11 lama di `com.android.systemui.miui.controlcenter.*`; `PluginManagerImpl` (mekanisme plugin AOSP) | `miui.systemui.controlcenter.MiuiControlCenter` (action `com.android.systemui.action.PLUGIN_MIUI_CONTROL_CENTER`), volume, MiPlay, notifikasi/pulau dinamis; lib native arm64 `libMiMainColor.so`, `libmglnative.so` |
| Ukuran kode | satu `classes.dex` | 6 dex, 6.650 file Java hasil dekompilasi; bagian control center: 507 file, sekitar 109 ribu baris |

## 2. Hambatan utama: kontrak sisi-host tidak ada

Plugin dikompilasi terhadap SystemUI HyperOS dan **tidak membawa** interface yang diminta dari host.
Di SystemUI Android 10 ini, mekanisme plugin AOSP ada, tapi interface `com.android.systemui.plugins.miui.*` tidak ada
(control center MIUI 11 masih tertanam langsung di host).

- Interface host yang dipakai plugin (seluruh fitur): 40 kelas. Yang ada di host Android 10: 16, yang cocok penuh: 11.
- Dari 199 referensi method ke kelas host, **143 tidak ada** di host Android 10.
- Khusus control center: 17 interface (`ControlCenterPlugin`, `ControlCenterContent`, `MiuiQSHost`, `ShadeSwitchController`,
  `ShadeHeaderController`, `PanelExpandController`, `IUserTracker`, `SuperSaveModeController`, `PluginDumpManager`, ...).
  Hanya `MiuiQSTile` yang sudah ada di host (16 sisanya di-stub di `host-interfaces/`).
- Artinya host harus **ditulis** (bukan sekadar dikonfigurasi): 17 interface itu harus diimplementasikan di atas
  internal MIUI 11 (`ControlPanelController`, `ControlPanelWindowManager`, `ControlPanelWindowView`, dst).

## 3. Hambatan kedua: API framework

Dari 7.905 pemanggilan method `android.*` oleh plugin (dibandingkan dengan `android.jar` publik API 29 dan 34):

| Kategori | Jumlah | Arti |
|---|---|---|
| ada di API 29 | 7.209 | aman |
| API baru (kelas atau method) | 463 (267 kelas + 196 method) | pasti tidak ada di Android 10, perlu guard atau shim |
| hidden / milik MIUI | 233 (140 kelas + 93 method) | belum bisa dipastikan tanpa framework perangkat; sebagian ada sebagai hidden API di Android 10 |

Contoh API baru: `MediaRouter2`, `RoutingSessionInfo.Builder`, `android.service.controls.Control`, `WindowInsetsAnimation*`, `Notification.CallStyle`.
Contoh hidden/MIUI: `MiuiSettings$SettingsCloudData`, `ActivityOptions.makeMiuiClipAnimation`, `MiuiCompositionSamplingListener`.
Selain itu plugin memakai framework MIUI baru (MAML, MiPlay, circulate) yang bisa berbeda dengan MIUI di perangkat.

## 4. Arsitektur yang disarankan [ANALISIS]

**Jangan** memodifikasi dan menandatangani ulang kedua APK:

1. Plugin ber-`minSdkVersion=34`. PackageManager Android 10 menolak mem-parse paket yang minSdk-nya lebih tinggi dari SDK perangkat.
2. Kedua APK memakai `sharedUserId=android.uid.system`. APK yang ditandatangani ulang tidak cocok dengan kunci platform ROM, sehingga paket ditolak.

Jalur yang tidak melewati kedua pemeriksaan itu: modul **LSPosed** yang di-scope ke `com.android.systemui` dan

1. memuat APK plugin **asli** lewat `PathClassLoader` (tanpa menginstalnya), dengan resource lewat `AssetManager.addAssetPath`;
2. menyuntikkan dex "host bridge" yang berisi 17 interface + implementasinya di atas internal MIUI 11;
3. meng-hook `ControlPanelWindowManager`/`ControlPanelController` agar menampilkan view dari `ControlCenterPlugin.getControlCenterContent()`;
4. menyediakan shim untuk ~463 API baru yang benar-benar dijalankan.

Target: Poco F1 (beryllium), MIUI 12, Android 10, Magisk + Zygisk Next + Vector. Risiko utama: SystemUI crash-loop.
Pemulihan: nonaktifkan modul dari Magisk safe mode, atau hapus lewat recovery.

## 5. Status pekerjaan

| Fase | Status |
|---|---|
| 0. Audit kelayakan | selesai, reproducible (`tools/run_audit.sh`) |
| 1. Stub 16 interface host (`host-interfaces/`) | selesai sebagian: 58 signature dari referensi dex, terkompilasi |
| 2. Lengkapi kontrak interface yang *diimplementasi* plugin dari bytecode | `ControlCenterPlugin` dan `ControlCenterContent` sudah diisi tapi **INFERRED**; sisanya belum |
| 3a. Stage 1 probe (modul Vector, baca-saja): `loader-module/`, `docs/STAGE1.md` | **selesai dan berjalan di Poco F1**, hasil di `docs/PROBE_RESULT_1.md`: 1/17 interface ada, 699/1087 kelas termuat |
| 3a'. Stage 2 probe v0.3 (menyuntik stub interface ke classloader plugin) | **selesai dan berjalan**: 17/17 interface, 1081/1087 kelas termuat, entry `MiuiControlCenter` termuat (`docs/PROBE_RESULT_2.md`) |
| 3a''. Stage 3 probe v0.4 (refleksi kontrak + shim VpnManager/MiEvent, tanpa eksekusi) | **selesai dan berjalan**: 1083/1087 termuat, kontrak 5 interface cocok, 10 interface harus disediakan host (`docs/PROBE_RESULT_3.md`) |
| 3a'''. Stage 4 probe v0.5 bagian A (resource plugin, instansiasi `MiuiControlCenter`) | **selesai dan berjalan**: 1087/1087 kelas, resource terbaca, instansiasi ok (`docs/PROBE_RESULT_4.md`). Bagian B (`onCreate`) sudah dijalankan: tanpa crash, gagal di `miui.util.DeviceLevel` (`docs/PROBE_RESULT_6.md`) |
| 3a''''. Gap framework MIUI (probe v0.6/0.7) | 7/24 kelas hilang (shim ditulis); pemeriksaan tiap anggota pada 17 kelas lain ada di v0.7 (`docs/PROBE_RESULT_8.md`) |
| 3b. Host bridge (17 interface di atas MIUI 11) | belum, ditentukan oleh hasil probe |
| 4. Loader LSPosed + hook window control center | belum |
| 5. Shim API baru | belum |
| 6. Uji di perangkat, logcat, perbaikan | belum, butuh perangkat |

Fase 3 sampai 6 adalah pekerjaan rekayasa besar dan berulang (siklus ubah, pasang, lihat logcat). Tidak ada yang sudah diuji di perangkat.
