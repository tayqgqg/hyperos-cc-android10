# Stage 1: probe (hanya membaca, tidak mengubah UI)

Tujuan: memuat plugin HyperOS **asli** ke proses SystemUI Poco F1 dan mencatat persis apa yang gagal di-resolve.
Hasilnya menentukan isi fase berikutnya (host bridge dan shim API). Belum ada control center baru yang tampil.

## Komponen
1. `loader-module/` modul Vector/LSPosed (scope: `com.android.systemui`). Dibuild oleh GitHub Actions (job `probe-apk`, artifact `hypercc-probe-debug`).
2. `magisk/make_plugin_module.sh` membuat modul Magisk systemless yang hanya menaruh `MIUISystemUIPlugin.apk` di
   `/system/etc/hyperos_cc/` (label SELinux `system_file`, bisa dibaca SystemUI). Tidak menginstal aplikasi apa pun.

## Langkah (Termux)
```bash
pkg install zip -y
cd ~/hyperos-cc-android10
cp /sdcard/Download/MIUISystemUIPlugin.apk inputs/      # APK plugin asli
./magisk/make_plugin_module.sh                          # hasil: build/HyperCC-plugin-payload.zip
```
1. Flash `build/HyperCC-plugin-payload.zip` lewat Magisk > Modules > Install from storage. Reboot.
2. Ambil APK probe dari GitHub: tab Actions > run terbaru > Artifacts > `hypercc-probe-debug`. Pasang APK-nya.
3. Di Vector: aktifkan modul **HyperCC Probe** (scope `com.android.systemui` sudah otomatis). Reboot, atau restart SystemUI dengan `su -c "killall com.android.systemui"`.
4. Tunggu sekitar 30 detik, lalu ambil laporan:
```bash
su -c "cat /data/user/0/com.android.systemui/files/hypercc_probe.txt" > ~/hypercc_probe.txt
su -c "logcat -d -s HyperCC" >> ~/hypercc_probe.txt
```
5. Kirim isi `hypercc_probe.txt` ke saya.

## Membaca laporan tanpa logcat (v0.2)
Mulai v0.2 setiap baris probe juga ditulis lewat log Vector. Buka **Vector > Logs**, cari baris berawalan `HyperCC|`
(ada juga `HyperCC: ...` untuk tahap hook). Pakai kotak pencarian "HyperCC" lalu salin atau ekspor/simpan lognya dan kirim.
Lokasi APK plugin yang dicoba (berurutan): `/system/etc/hyperos_cc/`, `/sdcard/Download/`, `/data/local/tmp/`.
Jadi modul Magisk payload boleh dilewati: cukup taruh `MIUISystemUIPlugin.apk` di folder Download HP.

## Probe v0.3 (Stage 2)
Probe menjalankan dua pass dan menulis keduanya ke Vector Logs: pass 1 = baseline, pass 2 = dengan stub interface dari `host-interfaces/`
yang dipaketkan di dalam modul. Bandingkan baris `loaded OK / failed` kedua pass dan baris `external classes still missing`.
Laporan lengkap juga ada di `/data/user_de/0/com.android.systemui/files/hypercc_probe.txt` (baca dengan root, bukan lewat `/data/user/0`).

## Keamanan
- Probe berjalan di thread latar, menunggu 10 detik setelah SystemUI start, dibungkus try/catch dan tidak mengubah UI.
- Kalau SystemUI tetap bermasalah: matikan modul HyperCC Probe di Vector, atau matikan modul payload di Magisk. Kalau tidak bisa masuk sistem, hapus `/data/adb/modules/hypercc_plugin_payload` lewat TWRP.

## Yang belum diverifikasi
Saya tidak bisa menjalankan Gradle/Android SDK di sini, jadi **build APK belum pernah dijalankan**. Kode Java-nya lolos `javac` terhadap android.jar API 29,
tapi konfigurasi Gradle baru teruji saat CI jalan. Kalau job `probe-apk` merah, kirim lognya.
Belum pasti pula apakah SELinux mengizinkan SystemUI membaca `/system/etc/hyperos_cc/`; probe akan melaporkannya.

## Probe v0.4 (Stage 3)
Pasang APK baru dari artifact `hypercc-probe-debug` (versionCode 4), restart SystemUI, lalu ambil lagi Vector Logs / `hypercc_probe.txt`.
Bagian baru di laporan setelah `ENTRY declared methods`:
- `ENTRY ctor/method` dan `SUPER ...`: konstruktor dan method `MiuiControlCenter` serta `PluginBase` (menentukan cara memicu lifecycle plugin)
- `IFACE <nama>: implementers=N` dan `contract check: ok/missing/returnDiff`: apakah stub kita cocok dengan yang diimplementasi plugin
- `public methods not in stub`: method publik implementer yang belum ada di stub (bahan melengkapi kontrak)
- `NESTED ExpandState`: bentuk sebenarnya (enum atau kelas)
Tidak ada yang dijalankan atau diinstansiasi; murni refleksi.

## Probe v0.5 (Stage 4: eksekusi pertama)
Bagian A (selalu jalan): membuat `Resources` dari APK plugin (`addAssetPath`), mencetak beberapa nama resource, lalu menginstansiasi `MiuiControlCenter` (hanya konstruktor).
Baris laporan: `RES ...`, `INSTANCE ok` atau `INSTANCE FAILED` beserta rantai exception.

Bagian B (opsional, **hanya kalau Anda membuat file penanda**): memanggil `onCreate(pluginCtx, sysuiCtx)` di main thread, lalu `getControlCenterContent()`, `getContentView()`,
`getExpandState()`, lalu `onDestroy()`. Tidak ada yang dipasang ke window. Aktifkan dengan salah satu:
```bash
su -c "touch /data/user_de/0/com.android.systemui/files/hypercc_oncreate"
# atau tanpa root: buat file kosong /sdcard/Download/hypercc_oncreate
su -c "killall com.android.systemui"
```
Pengaman: file `hypercc_inflight` dibuat sebelum bagian B dan dihapus setelah selesai. Kalau SystemUI crash di tengah, percobaan berikutnya otomatis melewati bagian B
(hapus `hypercc_inflight` untuk mengulang). Laporan ditulis ke disk sebelum bagian B dimulai, jadi tetap ada walau SystemUI mati.
Urutan yang disarankan: jalankan dulu **tanpa** penanda dan kirim hasilnya, baru aktifkan bagian B.
Setelah selesai, hapus penanda dan matikan modul probe di Vector.

## v0.5.1: watchdog dan perilaku bagian B
- Probe sekarang punya watchdog: kalau thread probe diam lebih dari 6 detik, laporan memuat baris `WATCHDOG` beserta stack thread probe dan main thread (maks 3 kali). Ini menunjukkan di mana ia macet.
- Kalau penanda `hypercc_oncreate` ada, scan Stage 3 dilewati (kontraknya sudah tercatat) dan probe langsung ke Stage 4 bagian B.
- Cara memastikan penanda terbaca: cari baris `part B marker present=true` di laporan.

## Daftar kelas framework MIUI yang dirujuk plugin (`tools/fwrefs.py`)
Butuh python3 saja (Termux: `pkg install python`). APK plugin tidak perlu dikirim; cukup keluaran perintahnya.
```bash
cd ~/hyperos-cc-android10
python3 tools/fwrefs.py /sdcard/Download/MIUISystemUIPlugin.apk > ~/fwrefs_summary.txt
python3 tools/fwrefs.py /sdcard/Download/MIUISystemUIPlugin.apk miui.util.DeviceLevel > ~/fw_devicelevel.txt
cat ~/fw_devicelevel.txt
```
Ringkasan = satu baris per kelas (jumlah method, jumlah field, nama). Perintah kedua mencetak semua method dan field `DeviceLevel`.
Kirim isi kedua file. Kelas yang sudah ada di MIUI 12.0.3 tidak perlu shim; yang tidak ada akan saya buatkan.

## Probe v0.6
Baris baru: `FW present|MISSING <kelas>` dan `FW missing: N/24` (sebelum bagian B). Shim `miui.util.DeviceLevel` ditambahkan.
Untuk menulis shim kelas lain, kirim juga daftar lengkap rujukan (JSON kecil):
```bash
python3 tools/fwrefs.py /sdcard/Download/MIUISystemUIPlugin.apk --json ~/storage/downloads/fw_refs.json
```

## Probe v0.7
Baris baru `FWM ...` dan `FWM members checked ...`. Jika bagian B tidak jalan dengan pesan `previous attempt did not finish`:
```bash
su -c "rm /data/user_de/0/com.android.systemui/files/hypercc_inflight"
```

## Probe v0.8
Lihat `docs/PROBE_RESULT_9.md`. Laporan sekarang per run: `su -c "ls /data/user_de/0/com.android.systemui/files/"` lalu ambil `hypercc_probe_*.txt` terbaru.
Untuk bagian B: buat penanda `hypercc_oncreate`, restart SystemUI. Sentinel versi lama dihapus otomatis; bila v0.8 sendiri crash, hapus manual:
```bash
su -c "rm /data/user_de/0/com.android.systemui/files/hypercc_inflight"
```
