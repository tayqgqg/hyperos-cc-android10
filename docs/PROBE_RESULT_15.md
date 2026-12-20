# Probe v0.19 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.20

## Hasil v0.19
- Patch `UserTrackerImpl` berhasil: `PATCH verify: getUserId=0 getUserHandle=UserHandle{0} getUserContext=... getUserProfiles=List(1)`. Field memakai `$delegate` (SynchronizedDelegate) dan terisi benar.
- Dagger graph selesai dibangun dan `MainPanelController.onCreate` berjalan (mainstack: `updatePanelSize`, `BrightnessSliderController`, `MainPanelContentDistributor`).
- Kegagalan baru: `DeviceCenterEntryController.onCreate` -> `KeyguardManager.addKeyguardLockedStateListener(Executor, listener)` (API 33, tidak ada di Android 10) -> `NoSuchMethodError`, membatalkan seluruh `getControlCenterContent`.

## v0.20
- `ControlCenterViewController.dispatchCreate` di-hook: exception tiap controller anak ditelan dan dicatat (`GUARD controller swallowed in <kelas>`), anggota kelasnya dicetak sekali (`B diag class`).
  Satu putaran sekarang mendaftar semua controller yang gagal, bukan hanya yang pertama.
