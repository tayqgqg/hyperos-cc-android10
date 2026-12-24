# hyperos-cc-android10

Eksperimen membawa control center ala iOS/HyperOS (plugin `MIUISystemUIPlugin` 17.1.5) ke SystemUI MIUI berbasis Android 10.
Diuji di satu perangkat: Poco F1 (beryllium), MIUI 12.0.3, dengan root.

**Status: modul v0.59.22, masih eksperimen.** Modulnya bernama "HyperCC Probe" dan menulis log diagnostik.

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
- **v0.59.18 (APK v24)**: popup kartu media mengikuti setelan **Animasi buka** (belum dites di perangkat)
  - iOS, OxygenOS, One UI, HyperOS, dan Pixel memakai kecepatan dan pantulan masing-masing; Tanpa animasi langsung muncul; Bawaan tidak berubah.
- **v0.59.17 (APK v23)**: popup kartu media
  - Ketuk atau tahan kartu media: kartu membesar di tempat menjadi popup; sampul, judul, dan tombol bergerak dari posisinya di kartu, tile lain memudar.
  - Ketuk di luar popup atau tombol kembali mengecilkannya lagi ke kartu (sebelumnya ketuk di luar menutup seluruh panel).
  - Geser ke atas dan ikon ♫ tetap membuka halaman pemutar seperti sebelumnya.
- **v0.59.16 (APK v22)**: tile Fokus (belum dites di perangkat)
  - Di mode edit judulnya tetap "Fokus", tidak berubah menjadi "DND".
  - Sekali ketuk membuka panel Fokus (Jangan Ganggu, Tidur, Senyap, Pengaturan Fokus), sama seperti tahan lama.
- **v0.59.15 (APK v21)**: pil notifikasi tidak lagi menampilkan sekilas pil musik "Pratinjau pil" saat menutup atau muncul tanpa musik (belum dites di perangkat)
- **v0.59.14 (APK v20)**: menu daya diperluas di mode landscape (belum dites di perangkat)
  - Baris tidak lagi bertumpuk: ukuran tombol mengikuti tinggi layar dan menu diletakkan di tengah.
  - Latar blur sekarang juga dibuat di landscape.
  - Tampilan portrait tidak berubah.
- **v0.59.13 (APK v19)**: patah-patah saat panel dibuka (belum dites di perangkat)
  - Dari `gfxinfo framestats` yang sama (diambil sebelum v0.59.12): frame awal buka tertahan sekitar 0,2 detik (86, 115, dan 109 ms). Penyebabnya belum diketahui.
  - Dump diagnostik (`TREE`, `LIVE state`, `LIVE obj`, `LIVE report`) sekarang mati secara bawaan. Waktunya (1,5 dan 3 detik setelah buka) cocok dengan kelompok frame lambat. Nyalakan lagi dengan penanda `hypercc_diag`.
  - Baris log baru `SLOW showPanel/measure/layout/overlays N ms` untuk langkah yang lebih dari 16 ms, untuk mencari penyebab jeda awal.
- **v0.59.12 (APK v18)**: patah-patah, berdasarkan `gfxinfo framestats` panel (median 10,8 ms, 90% di bawah 21,5 ms; angka 22/65 ms yang sebelumnya tertulis di sini salah) (belum dites di perangkat)
  - Pencarian field tile di-cache; sebelumnya melempar banyak exception berkali-kali per detik.
  - Cek file penanda, mode edit, dan daftar yang digulir tidak lagi diulang tiap frame.
  - Pencarian ulang kartu ditunda selama animasi berjalan.
  - Tile yang memudar tidak lagi digambar ke buffer terpisah (beban GPU).
- **v0.59.11 (APK v17)**: (belum dites di perangkat)
  - Kapsul Fokus ganda di belakang kartu konektivitas: kapsul sekarang hanya satu objek selama proses hidup, dan tidak menggambar apa pun kalau tidak sedang menutupi kartu DND. Penyebab pasti belum terbukti.
  - Log `STYLE capsule` mencatat posisi kartu yang ditutupi, untuk melacak kalau masih muncul.
- **v0.59.10 (APK v16)**: perbaikan patah-patah (belum dites di perangkat)
  - Penyebab yang ditemukan di kode: setiap baris log menulis ulang seluruh file log (ratusan KB, dua file) di thread utama. Sekarang ditulis di latar belakang, digabung tiap 1,5 detik. Baris crash tetap ditulis langsung.
  - Ukuran log di memori dibatasi.
  - Dump tampilan hanya pada 2 kali buka pertama.
  - Pemanggilan refleksi per frame di-cache.
- **v0.59.9 (APK v15)**: (belum dites di perangkat)
  - Lepas jari: buka, tutup, dan batal memakai pegas yang meneruskan kecepatan jari, bukan durasi/kurva tetap.
  - Selama ditahan, kontrol mengikuti jari lebih rapat.
  - iOS, OxygenOS, One UI, HyperOS, Pixel memakai pegas fisika sendiri (kecepatan dan pantulan berbeda), terinspirasi karakter gerak tiap OS, bukan mesin aslinya.
  - Panel tahan-lama memakai pegas yang sama per gaya.
  - Langkah animasi mengikuti waktu vsync supaya lebih rata.
  - "Bawaan": animasi tile plugin tidak diubah; hanya gerak saat jari dilepas yang ikut diperbarui.
- **v0.59.8 (APK v14)**: (belum dites di perangkat)
  - "Animasi buka: Bawaan" memakai lagi animasi asli plugin. Pilihan lain tidak berubah.
  - Diperbaiki: ikon Mode Pesawat dan kartu DND asli sempat terlihat saat panel digeser cepat.
  - Diperbaiki: kapsul Fokus tertinggal sendirian di layar saat panel ditutup.
- **v0.59.7 (APK v13)**: diperbaiki: semua pilihan "Animasi buka" terlihat sama karena animasi bawaan plugin masih berjalan. Animasi plugin dimatikan saat buka dan saat tutup lewat ketukan (belum dites di perangkat).
- **v0.59.6 (APK v12)**: saklar "Animasi buka gaya HyperOS" diganti pilihan **Animasi buka**: Bawaan, iOS, OxygenOS, One UI, HyperOS, Pixel, Tanpa animasi (belum dites di perangkat).
- **v0.59.5 (APK v11)**: (belum dites di perangkat)
  - Diperbaiki: tile di panel dan bagian System toggles mengecil, bergeser, atau tumpang tindih karena sisa animasi buka/tutup.
  - Setelan "Animasi pembukaan bawaan" diganti "Animasi buka gaya HyperOS": baris kontrol menyebar dari atas. Mati = zoom seperti v0.59.4.
  - Kartu konektivitas ikut bergerak bersama animasi.
- **v0.59.4 (APK v10)**: animasi dibuat lebih halus, mengikuti video acuan (belum dites di perangkat).
  - Buka/tutup: latar blur dulu, lalu seluruh kontrol membesar/mengecil bersama dari satu titik (dulu jatuh per baris).
  - Gerakan memakai pegas tanpa pantulan, jadi tidak tersentak saat jari dilepas. Jendela baru dibuang setelah animasi tutup selesai.
  - Blur latar diperbarui mengikuti frame layar, bukan timer 16 ms.
  - Panel tahan-lama (gaya "Bawaan") dan panel volume memakai pegas; panel tahan-lama dan konektivitas sekarang menutup dengan memudar.
- **v0.59.3 (APK v9)**: volume dan kecerahan tidak lagi berubah sendiri saat panel dibuka; hanya geseran atau ketukan di slider yang diteruskan ke sistem (dites di perangkat, aman).
- **v0.59.2**: kapsul Fokus hanya menutupi kartu DND (tidak lagi tile lebar lain) dan disembunyikan di mode edit; header jam disembunyikan di landscape; ekspor/impor/atur ulang semua setelan dan perbaikan pita gelap dipindahkan dari APK ke source (belum dites di perangkat).
- **v0.59.1**: panel media dan blur landscape; kredit @aarsyah dipulihkan.
- **v0.59.0**: header hilang saat daftar digulir; warna tombol rotasi kembali normal.
- **v0.58.0**: kartu koneksi 3 besar + 4 kecil, tombol Fokus, warna ikon; pengaman anti-crash pulih sendiri.
- **v0.57.0**: strip status bar ikut gelap; baris status gaya iOS di panel.
- **v0.56.0**: latar panel menutup area status bar di layar bernotch.
- **v0.55.0**: animasi, latar blur, dan ikon menu daya disamakan dengan video acuan.
- **v0.54.0**: menu geser menggantikan menu daya MIUI lewat tombol power.
- **v0.53.0**: pencatat menu daya di Sistem Android (hanya mencatat).
- **v0.52.0**: Menu daya diperluas; panel volume dinaikkan sedikit (belum dites di perangkat).
- **v0.51.0**: panel volume pindah ke kanan dan bisa dibesarkan (belum dites di perangkat).
- **v0.50.0**: Panel volume iOS; perbaikan header yang tetap tampil; "Tombol atas" jadi "Header" (belum dites di perangkat).
- **v0.49.0**: saklar hijau untuk setelan Aktif/Mati di Kustomisasi (belum dites di perangkat).
- **v0.48.0**: setelan berpilihan tampil sebagai daftar bercentang; posisi Tombol atas (belum dites di perangkat).
- **v0.47.0**: Ikon iOS dan pilihan animasi tahan tile (belum dites di perangkat).
- **v0.45.0**: Animasi goyang dan Animasi pembukaan bawaan; setelan Tombol atas diperbaiki (belum dites di perangkat).
- **v0.44.0**: bagian Kustomisasi (buram latar, ekspor/impor/atur ulang tata letak).
- **v0.43.0**: ikon tile sistem di Cari Kontrol; pinggiran putih kartu konektivitas di mode edit diperbaiki.
- **v0.42.0**: lembar Cari Kontrol di mode edit.
- **v0.41.0**: pengaturan pil musik di panel; pil notifikasi menyala secara bawaan.
- **v0.39.96 - v0.40.0**: pil musik (MusicIsland) digabung ke modul.
- **v0.39.95**: slider dan kartu DND berbentuk kapsul (belum di-compile/dites).\n- **v0.39.94**: warna latar pemutar besar sedikit lebih hidup dan lebih terang (belum di-compile/dites).\n- **v0.39.93**: latar blur di sekeliling pemutar besar mengikuti warna sampul album; kartunya tetap gelap (belum di-compile/dites).
- **v0.39.84**: tampilan kartu konektivitas disamakan dengan kartu media (latar gelap transparan); view bawaan plugin disembunyikan di luar mode edit (belum dites di perangkat).
- **v0.39.83**: tahan kartu 2x2 di mode edit untuk menggeser; modul memanggil `ItemTouchHelper.startDrag` dan menulis `GROUP drag` ke log (belum dites di perangkat).
- **v0.39.82**: kartu konektivitas juga dipasang di tampilan 2x2 (`CCNewTileCardView`), dengan empat lingkaran seperti ukuran 1x1; sudut kartu disesuaikan (belum dites di perangkat).
- **v0.39.81**: kartu menempel pada tampilan Mode Pesawat terbesar yang terlihat, dan log menulis `GROUP candidates:`. Ukuran 2x2 masih tampil sebagai tile bawaan.
- **v0.39.80**: kartu konektivitas 2x2 di grid (belum dites di perangkat). Ketuk lingkaran untuk menyalakan/mematikan, ketuk bagian lain untuk membesarkan, ketuk di mode edit untuk memilih isinya. Menggantikan pemicu tahan lama di v0.39.79.
- **v0.39.79**: panel konektivitas besar.
- **v0.39.78**: tombol ✓ keluar dari mode edit lewat `MainPanelModeController.changeMode`.
- **v0.39.77**: controller mode edit diambil dari pembungkus Lazy. ✓ belum bisa menutup mode edit.
- **v0.39.76**: tombol ✓ tidak lagi hilang setelah panel dibuka ulang; tahan lama di mode edit tidak membuka detail tile.
- **v0.39.75**: tombol ✓ di mode edit; header jam dan baterai mati secara default; jarak atas 302 px menjadi 150 px.
- **v0.39.74**: perbaikan tombol Edit yang tidak bisa ditekan (`ClassCastException` pada tile yang dipulihkan).
- **v0.39.73**: tile yang ditambahkan dibuat ulang setelah SystemUI di-restart.
- **v0.39.72**: urutan dan penghapusan tile disimpan setelah restart.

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
