# Probe v0.15 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.16

## Hasil v0.15
- Hipotesis qualifier sdk **salah**: id `0x7f070b3d` sudah terbaca di resource plugin pada sdk 29 (`OK type=0x5 data=0x2801`), juga di 30..35. Sensus: dimen 2255 nama / 2254 terbaca, drawable 2821/2795, layout 492/491.
  (Run ini memakai override `hypercc_ressdk=34` karena file itu ada; pin sdk tidak diperlukan dan tidak mengubah hasil.)
- `B diag` saat gagal: resource plugin, `pctx.getResources()` dan `pctx.getApplicationContext().getResources()` semuanya membaca id itu; hanya resource SystemUI yang gagal.
  Jadi `BlurUtilsExt` membaca Resources milik **SystemUI**, bukan plugin.

## Penyebab paling mungkin
`PluginBase.onCreate(Context, Context)` dipanggil probe dengan urutan (plugin, sysui). Konvensi AOSP `Plugin.onCreate(Context sysuiContext, Context pluginContext)` memakai urutan
**(sysui, plugin)**. Dex rilis tidak menyimpan nama parameter, sehingga urutan di PROBE_RESULT_3 hanyalah dugaan. Dengan urutan terbalik, Dagger memberi `BlurUtilsExt` context SystemUI sebagai
context plugin, dan semua gejala cocok.

## v0.16
- `onCreate` dipanggil `(sysui, pluginCtx)`. Untuk membandingkan, buat file `hypercc_noswap` di `/data/user_de/0/com.android.systemui/files/` agar kembali ke `(plugin, sysui)`.
- Hapus file `hypercc_ressdk` (tidak perlu).
