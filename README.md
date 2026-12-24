# hyperos-cc-android10

Eksperimen membawa control center ala iOS/HyperOS (plugin `MIUISystemUIPlugin` 17.1.5) ke SystemUI MIUI berbasis Android 10.
Diuji di satu perangkat: Poco F1 (beryllium), MIUI 12.0.3, dengan root.

**Status: modul v0.59.23, masih eksperimen.** Modulnya bernama "HyperCC Probe" dan menulis log diagnostik.

## Versi APK (modul tertanam)

Modul sekarang juga bisa ditanam langsung ke `MiuiSystemUI.apk`, sehingga tidak perlu Vector/LSPosed maupun modul payload. Detailnya ada di [docs/APK_EMBED.md](docs/APK_EMBED.md).

| Versi APK | Perubahan | Dites di perangkat |
|---|---|---|
| v5 | Modul dan plugin tertanam. Panel lama masih terbuka dari kanan status bar | Ya (bug) |
| v6 | Panel lama tidak bisa dibuka lagi | Belum |
| v7 | Tulisan "Modified by @aarsyah" di bawah tombol Edit, membuka Telegram | Ya (membuka chat / Saved Messages) |
| v8 | Link diganti supaya membuka profil Telegram | Belum |
| v9 | Perbaikan volume, tile lebar, landscape, ekspor/impor (v0.59.3) | Ya (aman) |
| v10 | Animasi buka/tutup dan panel diperhalus (v0.59.4) | Ya (tile berantakan) |
| v11 | Tile dirapikan, animasi gaya HyperOS (v0.59.5) | Belum |
| v12 | Pilihan animasi buka (v0.59.6) | Ya (semua animasi sama) |
| v13 | Animasi plugin dimatikan (v0.59.7) | Ya (ikon pesawat berkedip) |
| v14 | Bawaan = animasi plugin, perbaikan kedipan (v0.59.8) | Belum |
| v15 | Animasi pegas fisika, mengikuti kecepatan jari (v0.59.9) | Ya (patah-patah) |
| v16 | Log tidak lagi menahan animasi (v0.59.10) | Belum |
| v17 | Perbaikan kapsul Fokus ganda (v0.59.11) | Belum |
| v18 | Kerja per frame dikurangi (v0.59.12) | Belum |
| v19 | Diagnostik di main thread dimatikan, pengukur buka panel (v0.59.13) | Belum |
| v20 | Menu daya di landscape (v0.59.14) | Belum |
| v21 | Kilasan pil musik setelah pil notifikasi (v0.59.15) | Belum |
| v22 | Tile Fokus: nama di mode edit dan ketuk membuka panel (v0.59.16) | Belum |
| v23 | Kartu media membesar menjadi popup (v0.59.17) | Ya (sesuai) |
| v24 | Popup kartu media mengikuti "Animasi buka" (v0.59.18) | Ya (semua pilihan terlihat sama) |

APK hasil jadi **tidak disimpan di repo ini**. Source di repo adalah modul probe sebelum ditanam: pemuat di APK, patch panel lama, dan tulisan kredit **belum ada di source**.

## Yang sudah jalan

- Panel dibuka dengan swipe ke bawah di sisi kanan status bar.
- Tile, kartu media, dan slider tampil.
- Kartu media mengikuti sesi media yang aktif (YT Music, Spotify, dll): judul, artis, sampul, dan tombol play/pause/sebelumnya/berikutnya. Ketuk (atau tahan) kartu membesarkannya menjadi pemutar besar berisi sampul, posisi lagu, tombol, dan volume; ketuk sampul membuka aplikasi pemutar, ketuk di luar atau tombol kembali mengecilkannya. Ketuk tombol play/pause/sebelumnya/berikutnya mengendalikan sesi yang diputar; tombol perangkat (atau "⋯" di pemutar besar) membuka panel suara/keluaran.
- Panel mengikuti jari saat dibuka: tarik ke bawah dari sisi kanan status bar. Animasi tile bawaan plugin tetap jalan. Menutup adalah kebalikan dari membuka: geser ke atas dan panel mengikuti jari (memudar dan naik 12% tinggi layar), lepas jari lalu panel menyelesaikan gerakannya. Sejak v0.39.46 gestur tutup juga menggerakkan tile lewat `onExpandChange` / `onExpandFinish` milik plugin (tile melipat mengikuti jari seperti HyperOS asli); membuka masih lewat `showPanel`. Ketuk area kosong, tombol kembali, dan menutup lewat plugin memakai animasi balik yang sama (120-280 ms).
- Latar blur mengikuti rasio blur plugin: memudar saat membuka/menutup dan hilang saat slider kecerahan ditahan.
- Edit tile: urutan, penghapusan, penambahan, dan ukuran lebar tile disimpan dan bertahan setelah SystemUI di-restart.
- Mode edit punya tombol ✓ di kanan atas untuk keluar (sejak v0.39.78). Selama mode edit, tahan lama tidak membuka detail tile.
- Header jam dan baterai mati secara default (sejak v0.39.75), jadi jarak atas panel lebih kecil. Nyalakan lagi dengan `hypercc_header`.
- Slider kecerahan dan volume media tersambung ke sistem, dan isiannya mengikuti level. Slider kecerahan memakai rentang kecerahan MIUI dan kurva gamma yang sama dengan slider sistem, jadi posisinya sama.
- Latar belakang panel diblur.

## Mode edit: Cari Kontrol

Di mode edit, ketuk **+ Tambah Kontrol**. Lembar ini berisi kolom cari, daftar kontrol per kategori (ketuk untuk menambah/menghapus, biru = aktif), dan bagian **Kustomisasi**:

| Setelan | Fungsi |
|---|---|
| Header | Baris bilah status / Di atas kontrol / Disembunyikan (bawaan) |
| Animasi buka | Bawaan (animasi plugin) / iOS / OxygenOS / One UI / HyperOS / Pixel / Tanpa animasi; dipakai saat buka dan tutup |
| Animasi goyang | Mati / Sedang / Penuh, hanya kontrol kecil |
| Ikon iOS | Ikon gaya iOS di Cari Kontrol dan kartu konektivitas (12 kontrol, bawaan mati) |
| Animasi tahan tile | Bawaan / iOS / OxygenOS / One UI / HyperOS / Pixel / Tanpa animasi, untuk panel besar tahan-lama (pemutar musik belum) |
| Panel volume iOS | Kapsul volume di kanan layar dengan tombol senyap dan jangan ganggu; tahan atau geser ke kiri untuk membesarkan (4 slider dan timer). Bawaan mati |
| Menu daya diperluas | Menu geser: matikan, mulai ulang, Recovery, Fastboot, restart SystemUI (bawaan mati). "Coba menu daya" menampilkannya langsung |
| Buram latar belakang | 0–100% |
| Pulau musik | Pengaturan pil musik dan notifikasi |
| Ekspor / Impor semua setelan | File `.json` berisi semua setelan mod, folder dan file dipilih sendiri |
| Atur ulang semua setelan | Ketuk dua kali; cadangan otomatis disimpan ke `Download` |

Belum dibuat: UI membulat, bagian Modul.

## Changelog

- **v0.59.23**: geser ke samping antara notifikasi dan panel kanan (belum dites di perangkat)
  - Di notifikasi, geser ke kiri di area kosong membuka panel kanan. Di panel, geser ke kanan kembali ke notifikasi.
  - Kedua halaman mengikuti jari, latar memudar, dan lepas jari diselesaikan dengan pegas sesuai kecepatan.
  - Geser pada kartu notifikasi tetap untuk menghapusnya.
- **v0.59.22**: panel kanan bisa ditarik dari layar home (belum dites di perangkat)
  - Usap ke bawah di paruh kanan home membuka panel dan mengikuti jari. Paruh kiri tetap membuka notifikasi.
  - Sentuhan diambil dari `onStatusBarMotionEvent` yang dikirim MiuiHome ke SystemUI.
- **v0.59.21**: panel tidak lagi terpangkas di bawah saat "Hide full screen indicator" dimatikan (belum dites di perangkat)
  - Jendela panel, menu daya, dan volume yang diperbesar memakai ukuran layar penuh saat gestur layar penuh aktif. Mode tombol navigasi tidak berubah.
- **v0.59.20**: perbaiki glitch saat kartu media dibuka dan ditutup (belum dites di perangkat)
  - Tile besar "Airplane mode" (dan kartu "DND" bawaan plugin) tidak lagi muncul sekilas saat popup ditutup: kartu konektivitas dan pil Fokus tidak dilepas selama popup terbuka.
  - Garis/bingkai di atas kartu media hilang: panel di belakang popup tidak lagi dikecilkan, hanya memudar.
  - Kartu media tidak lagi hilang sesaat dan meninggalkan tempat kosong di awal buka dan akhir tutup.
- **v0.59.19**: gerakan popup kartu media disamakan dengan **Animasi buka** panel (belum dites di perangkat)
  - Sebelumnya semua pilihan terlihat sama: kartu hanya membesar, yang beda cuma kecepatan dan pantulan.
  - iOS tumbuh dari kanan atas, OxygenOS meluncur dari atas, One UI naik dari bawah, HyperOS merenggang dari atas, Pixel pudar dengan letupan kecil, Tanpa animasi langsung muncul.
  - Bawaan tetap membesar dari kartu.

## Keterbatasan

- Blur berupa satu tangkapan layar saat panel dibuka, jadi latar tidak bergerak. Hanya posisi potret.
- Belum semua tile dan panel detail diuji.
- Tile VoWiFi (`vowifi1`, `vowifi2`) tidak bisa dibuat oleh SystemUI di perangkat uji, jadi tidak muncul.
- Sebagian fitur plugin memakai API di atas Android 10. Error-nya ditahan supaya SystemUI tidak mati, tetapi fiturnya tidak jalan (contoh: efek tahan lama).

## Kebutuhan (cara modul terpisah)

Bagian ini dan **Pasang** di bawah berlaku untuk build dari source di repo. Untuk versi APK, lihat [docs/APK_EMBED.md](docs/APK_EMBED.md).

- Root (Magisk atau yang kompatibel) dan Vector/LSPosed.
- `MIUISystemUIPlugin.apk` asli. APK ini **tidak disertakan** di repo.

Risiko ditanggung sendiri: modul ini berjalan di dalam proses SystemUI. Siapkan cara menonaktifkan modul kalau terjadi bootloop.

## Pasang

1. Buat modul payload, lalu flash hasilnya (`build/HyperCC-plugin-payload.zip`) lewat Magisk dan reboot.
   ```bash
   mkdir -p inputs && cp /sdcard/Download/MIUISystemUIPlugin.apk inputs/
   ./magisk/make_plugin_module.sh
   ```
2. Unduh APK dari tab Actions (artifact `hypercc-probe-debug`), lalu pasang.
3. Di Vector, aktifkan **HyperCC Probe** (scope `com.android.systemui`).
4. Nyalakan mode live dan restart SystemUI.
   ```bash
   F=/data/user_de/0/com.android.systemui/files
   su -c "touch $F/hypercc_live"
   su -c "killall com.android.systemui"
   ```
5. Tunggu sekitar 30 detik, lalu swipe.

## Penanda (marker) kontrol

Semua berupa file di `/data/user_de/0/com.android.systemui/files/`.

| File | Fungsi |
|---|---|
| `hypercc_live` | Menyalakan mode live. Hapus untuk mematikan. |
| `hypercc_diag` | Menyalakan lagi dump diagnostik setelah panel dibuka (bisa membuat patah-patah). |
| `hypercc_open` | Membuka panel (juga saat layar terkunci). |
| `hypercc_hide` | Menutup panel. |
| `hypercc_notilefix` | Mematikan perbaikan State.spec untuk tile (tile redup saat mati). |
| `hypercc_nomedia` | Mematikan sambungan kartu media ke sesi media. |
| `hypercc_nocards` | Mematikan tambahan tile WiFi, data seluler, dan Bluetooth. |
| `hypercc_nocascade` | Mematikan animasi buka bertahap (kembali ke fade dan geser). |
| `hypercc_noreaper` | Mematikan pembersih jendela panel yang tertinggal (penyebab home redup). |
| `hypercc_noblur` | Mematikan blur latar. |
| `hypercc_nodrag` | Mematikan drag buka yang mengikuti jari (kembali ke buka dengan animasi penuh). |
| `hypercc_plugindrag` | Menyalakan drag lewat `onExpandChange` / `onExpandFinish` plugin (eksperimen, belum diuji di perangkat). Default mati: drag memakai fade jendela modul. |
| `hypercc_noplugindrag` | Gestur tutup tidak lagi memanggil `onExpandChange` / `onExpandFinish` plugin (hanya fade jendela kita, seperti v0.39.45). |
| `hypercc_noclosedrag` | Mematikan gestur tutup buatan modul (kebalikan drag buka); gestur tutup bawaan plugin dipakai lagi. |
| `hypercc_battery16` | Memakai ikon baterai ala iOS 16 lagi. |
| `hypercc_header` | Menyalakan lagi header jam, tanggal, sinyal, dan baterai (berlaku setelah restart SystemUI). |
| `hypercc_noconnect` | Mematikan panel konektivitas besar. |
| `hypercc_nogroup` | Mematikan kartu konektivitas (ukuran tile Mode Pesawat bisa dikecilkan lagi di mode edit). |
| `hypercc_group` | Isi kartu konektivitas, satu tile per baris; empat pertama tampil di kartu. |
| `hypercc_tiles` | Daftar tile hasil edit. Hapus untuk kembali ke daftar bawaan. |
| `hypercc_small` | Memaksa tile WiFi, data seluler, dan Bluetooth kembali 1x1. |
| `hypercc_editpress` | Tahan lama di area kosong masuk mode edit (eksperimen, pernah membuat panel kosong). |
| `hypercc_notrigger` | Mematikan area swipe (berlaku setelah restart SystemUI). |

## Log dan pemulihan

Tiap run menulis satu file `hypercc_probe_<stamp>.txt` di folder files SystemUI (sejak v0.39.58: disimpan 20 run terakhir, sebelumnya 6).
Dari Termux, `hcc-push.sh log` menyalin semua run itu ke `Download/hcc-logs/` dan mencatat satu baris per run di `INDEX.md`
(versi, jumlah baris, hitungan `FAILED`, exception, `MAINWATCH`, `SLIDERS bars replaced`, selesai atau belum). Push juga dicatat di index yang sama.

```
bash ~/hcc-push.sh log "catatan singkat apa yang terlihat di layar"
bash ~/hcc-push.sh note "catatan tanpa menyalin log"
```

Cara manual, hanya log terbaru:

```
su -c "cat /data/user_de/0/com.android.systemui/files/hypercc_probe.txt" > ~/storage/downloads/probe_latest.txt
```

Mematikan mode live kalau SystemUI bermasalah:
```bash
su -c "rm -f /data/user_de/0/com.android.systemui/files/hypercc_live"
su -c "killall com.android.systemui"
```

Kalau log menulis `part B skipped`, percobaan sebelumnya tidak selesai. Hapus `hypercc_inflight`, lalu restart SystemUI.

## Isi repo

- `loader-module/` modul Xposed (pemuat plugin, patch, jendela panel).
- `magisk/` pembuat modul payload plugin.
- `host-interfaces/`, `host-shims/`, `host-overrides/` stub dan pengganti untuk API yang tidak ada di Android 10.
- `tools/`, `data/` skrip dan hasil audit.
- `docs/` audit (`FEASIBILITY.md`), tahap probe awal (`STAGE1.md`), catatan hasil probe, dan `PLUGIN_EXPAND.md` (urutan panggilan gerakan buka/tutup plugin).
- `.github/workflows/ci.yml` CI: kompilasi stub, build APK, dan audit bila APK ada di `inputs/`.

## Menjalankan ulang audit

```bash
# letakkan APK (tidak di-commit) di inputs/
cp MIUISystemUIPlugin.apk MiuiSystemUI.apk inputs/
./tools/run_audit.sh
./host-interfaces/build.sh
```

Butuh python3, JDK 17+, curl. `android.jar` API 29/34 diunduh otomatis dari `Sable/android-platforms`.

## Catatan

APK Xiaomi tidak disertakan di repo ini. Jangan commit APK ke repo publik.

Penanda tambahan: `hypercc_noclosefade` mematikan animasi tutup buatan modul (kembali ke animasi tutup plugin).
