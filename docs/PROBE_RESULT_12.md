# Probe v0.16 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.17

## Hasil v0.16 (log Vector run 22:48:49; `probe_latest.txt` hanya memuat run kedua yang diblokir sentinel)
- **Dugaan urutan argumen terbukti**: dengan `onCreate(sysui, plugin)` masalah `0x7f070b3d` hilang dan `B onCreate returned` tercapai (~170 ms).
- Lalu `getControlCenterContent` mulai berjalan (main thread di `ControlCenterWindowViewCreator.createView`, lihat mainstack), tetapi SystemUI mati oleh dua thread latar:
  1. `ConnectivityThread`: `NoSuchMethodError: No virtual method getNetId()I in class android.net.Network` dari `SecurityController$networkCallback$1.onAvailable`
     (`Network.getNetId()` baru ada di Android 12+).
  2. `PluginBg`: `IllegalArgumentException: Receiver not registered` dari `UserBroadcastDispatcher$RegisterReceiverRunnable.run` -> `unregisterReceiver`
     (kemungkinan receiver didaftarkan lewat Context lain dari yang dipakai untuk `unregisterReceiver`; belum diselidiki).
- Pelajaran: setelah SystemUI mati sentinel tersisa, run berikutnya hanya mencetak `sentinel found`. Hapus `hypercc_inflight` sebelum mengulang.

## v0.17
- `installGuards`: hook `afterHookedMethod` yang menelan exception pada `SecurityController$networkCallback$1#onAvailable(Network)` dan
  `UserBroadcastDispatcher$RegisterReceiverRunnable#run`. Baris laporan `guard ok:` / `GUARD swallowed in ...`.
- Penangan uncaught menelan exception di thread non-main (kecuali `ConnectivityThread`) yang stack-nya memuat kelas `miui.systemui.*` (`GUARD swallowed uncaught ...`).
  Ini hanya agar probe bisa lanjut dan melaporkan; fungsi plugin terkait akan hilang. Matikan dengan file `hypercc_noguard`.
- Perbaikan sebenarnya (shim untuk `getNetId`, penyelidikan `unregisterReceiver`) menyusul setelah kita lihat apa lagi yang gagal.
