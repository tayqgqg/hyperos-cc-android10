# Hasil probe Stage 4 bagian B (Poco F1, MIUI 12.0.3, Android 10)

Eksekusi pertama kode plugin asli di proses SystemUI: **berjalan tanpa crash**, SystemUI tetap hidup, sentinel dibersihkan.

| Langkah | Hasil |
|---|---|
| `onCreate(pluginCtx, sysuiCtx)` di main thread | gagal pada langkah pertama yang menyentuh framework MIUI |
| Penyebab | `NoClassDefFoundError: miui.util.DeviceLevel` (kelas framework MIUI baru, tidak ada di MIUI 12.0.3) |
| Rantai pemanggil | `PluginManagerExt$needUninstallUpdateApp$2` -> `CommonUtils.getHyperOsVersion` -> `CommonUtils.<clinit>` -> `DeviceUtils.isMidLowLevel` -> `DeviceUtils.<clinit>` -> `DeviceLevel` |
| `onDestroy()` | gagal karena `lateinit pluginInstancesRepository` belum terisi (akibat `onCreate` yang tidak selesai; bukan masalah tersendiri) |

## Catatan penting
- `PluginManagerExt.needUninstallUpdateApp` dijalankan pada awal `onCreate`. Namanya menyiratkan plugin bisa mencoba menghapus "update app" miliknya sendiri
  berdasarkan versi HyperOS. Di perangkat ini paketnya tidak terpasang, tapi **jangan** pernah memasang APK plugin sebagai aplikasi, dan perhatikan cabang ini saat shim mengembalikan nilai bawaan.
- Ini pola yang akan berulang: setiap kelas framework MIUI baru yang disentuh `onCreate` akan menjadi satu `NoClassDefFoundError`. Menunggu satu per satu terlalu lambat,
  maka `tools/fwrefs.py` mendaftar sekaligus semua kelas `miui.*`/`com.miui.*`/`com.xiaomi.*` yang dirujuk plugin tetapi tidak didefinisikannya, lengkap dengan method dan field.

## Langkah berikut
Jalankan `tools/fwrefs.py` di APK plugin, kirim ringkasannya, lalu shim dibuat dalam satu putaran untuk semua kelas yang memang tidak ada di MIUI 12.0.3.
