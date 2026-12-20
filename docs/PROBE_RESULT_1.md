# Hasil probe v0.2 (Poco F1, MIUI 12.0.3, Android 10, uid 1000)

| Pengukuran | Hasil |
|---|---|
| Interface host `plugins.miui.*` terlihat oleh plugin | **1 dari 17** (hanya `MiuiQSTile`) |
| Kelas control center di plugin | 1.087 |
| Termuat tanpa jembatan apa pun | 699 (64%) |
| Gagal dimuat | 388 (36%) |
| APK plugin terbaca dari `/system/etc/hyperos_cc/` dan `/sdcard/Download/` | ya (31.484.145 byte) |
| SystemUI crash karena probe | tidak |

## Penyebab kegagalan
Hampir semua kegagalan satu akar: interface host yang hilang, lalu menjalar ke kelas lain yang bergantung padanya.
- `Dumpable` 163x, `ControlCenterContent` 16x, `MiuiQSHost` 7x, `ToggleSliderBase` 5x, `BrightnessControllerBase` 3x, `ControlCenterPlugin` 2x
- `MiuiControlCenter` (kelas masuk plugin) gagal karena `ControlCenterPlugin` tidak ada. `ClassNotFoundException "Didn't find class"` pada kelas plugin sendiri
  adalah gejala yang sama (definisi kelas gagal, bukan kelas tidak ada di APK).

## Celah di luar interface (hanya dua yang terdeteksi)
- `android.net.VpnManager` (API 31+): perlu shim
- `com.miui.misight.MiEvent`: kelas framework MIUI baru, tidak ada di MIUI 12.0.3: perlu shim

## Yang belum diketahui
Probe hanya memuat kelas dan membaca deklarasinya. Belum ada yang dijalankan, jadi belum diketahui API runtime
(`NoSuchMethodError` pada ~463 API baru) mana yang benar-benar dipanggil di jalur control center.

## Langkah berikutnya (Stage 2, v0.3)
Probe v0.3 menjalankan dua pass: baseline, lalu dengan stub interface kita di classloader plugin.
Target: jumlah gagal turun mendekati hanya dua celah di atas. Mungkin muncul masalah baru, misalnya
`ControlCenterContent.ExpandState` yang di stub berupa interface kosong padahal di plugin kemungkinan enum/kelas.
