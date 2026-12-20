# Probe v0.18 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.19

## Hasil v0.18
- `part B finished`, SystemUI tidak mati. `onCreate` dan `onDestroy` selesai. Layout `control_center` sudah mulai di-inflate (ConstraintLayout, VerticalSeekBar, Folme terlihat di `mainstack`), jadi masalah `RecyclerView cannot be cast` v0.17 teratasi.
- Kegagalan baru di `getControlCenterContent`, saat Dagger membuat `MainPanelContentDistributor` -> `QSListController` -> `TileQueryHelper` -> `provideUserTracker`:
  `NoSuchMethodError: No virtual method createContextAsUser(UserHandle,int) in class Context` di `UserTrackerImpl.setUserIdInternal` (kode AOSP yang dibundel plugin, API 30).
- `mainstack`: bukan hang. Enam sampel jatuh dalam ~230 ms, semuanya inflate/Dagger biasa.
- Yang masih sama: `Network.getNetId()` dan `unregisterReceiver` ditelan guard (thread latar), interface host tanpa implementasi memakai proxy no-op.

## v0.19
- `PluginPatches` (baru): pemanggil yang memakai API terlalu baru tidak bisa di-hook di titik panggilnya (gagal resolve), jadi pemanggilnya diganti.
  `UserTrackerImpl.initialize` dan `setUserIdInternal` diganti: memakai context yang diberikan (user saat ini), mengisi `userId/userHandle/userContext/userProfiles`
  (field biasa atau `$delegate`), tidak mendaftarkan receiver (`registerReceiverForAllUsers` juga API 31). Hasil dibaca balik lewat getter: baris `PATCH verify:`.
- Diagnostik baru: `PATCH members ...` (field dan method `UserTrackerImpl`) dan `B diag class ...` (anggota kelas plugin teratas di stack saat gagal),
  supaya patch berikutnya bisa ditulis tanpa putaran tambahan.
