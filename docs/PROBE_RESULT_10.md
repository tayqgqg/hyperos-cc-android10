# Probe v0.14 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.15

## Hasil v0.14
- Cast `PluginContext -> Application` sudah beres (tidak ada lagi `ClassCastException` OneTrack). `onCreate` berjalan lebih jauh dari v0.13:
  `PluginComponentInitializer` (Dagger), `AutoDensityControllerImpl`, `PluginLifecycleInteractor`, 8 dependency no-op proxy sudah terlayani.
- **Gagal lagi di titik yang sama dengan v0.12**: `BlurUtilsExt.updateResource` -> `Resources$NotFoundException: Resource ID #0x7f070b3d`
  (`dimen/secondary_max_blur_radius`).
- Koreksi kesimpulan v0.13/v0.14: "onCreate melewati titik itu" **tidak terbukti**. Di v0.13 SystemUI mati lebih dulu oleh OneTrack
  (thread lain), jadi `BlurUtilsExt` belum pernah dicapai. Sekarang terbukti masalah resource itu masih ada.
- `RES dimen entries ... 142` menyesatkan: id resource plugin berlubang (entri yang dibuang), hitungan berurutan berhenti di lubang pertama.
  v0.15 memakai sensus yang toleran lubang.
- `B onDestroy FAILED: NetworkCallback was not registered` hanya akibat `onCreate` gagal separuh jalan; v0.15 tidak memanggil `onDestroy`
  bila `onCreate` tidak selesai.
- `mainstack.txt` (dari run v0.13): hanya memperlihatkan main thread memuat kelas lewat `OverrideLoader`/`ChildFirstLoader`; bukan error.

## Hipotesis untuk 0x7f070b3d
`getResourceName` mengabaikan konfigurasi, `getValue` tidak. Id ini punya nama di plugin tetapi `getValue` gagal, artinya entrinya ada
hanya pada varian berkualifikasi (paling mungkin `values-v31+`, karena platform memasang sdk=29) yang tidak cocok dengan konfigurasi sekarang.
Alternatif: Resources yang dipakai `BlurUtilsExt` bukan milik plugin.

## v0.15
1. `ResSdk` + `PluginResources`: `AssetManager.setConfiguration(...)` (18 argumen, refleksi) dipanggil ulang dengan sdk lain, dan dipertahankan setelah
   setiap `updateConfiguration`.
2. Bagian A menguji id itu pada sdk 29 (platform) dan 30..35, mencetak sensus dimen/drawable/layout (`named` vs `resolve`). Bila tidak ada sdk yang
   berhasil, menguji varian tablet/landscape/night pada sdk 34.
3. Otomatis memasang sdk 34 bila id itu berhasil di 34, kalau tidak sdk terendah yang berhasil. Override manual: isi file
   `/data/user_de/0/com.android.systemui/files/hypercc_ressdk` dengan angka sdk.
4. Bila bagian B masih gagal dengan `NotFoundException`, laporan memuat `B diag ...`: apakah id itu terbaca oleh resource plugin, `pctx.getResources()`,
   `applicationContext` dan resource SystemUI saat gagal.
5. `onDestroy` dilewati bila `onCreate` gagal.

Belum dikompilasi (hanya diperiksa sintaksnya); CI `probe-apk` yang pertama kali menguji.
