# Probe v0.21 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.22

## Hasil v0.21
- `DEXREF` bekerja: `ControlCenterContent$ExpandState` punya `COLLAPSED`, `EXPANDED`, `EXPANDING` (tidak ada `COLLAPSING`). Enum stub diperbaiki.
- SystemUI restart berulang (log Vector, 5x `FATAL EXCEPTION: main`):
  `AbstractMethodError: PanelExpandController$Callback.onStretchHeightChanged(float)` dari `ControlCenterExpandController.notifyStretchHeightChanged` <- `SpreadRowsAnimator.onFrameCallback` (Choreographer).
  Stub `Callback` abstract padahal kelas plugin yang mengimplementasikannya tidak meng-override semua method (di interface asli sebagian punya body default).
  Crash terjadi setelah `part B finished`: frame callback plugin masih jalan setelah `onDestroy`. Marker `hypercc_oncreate` tidak dihapus, jadi tiap restart menjalankan probe lagi: loop.
- `hypercc_render.png` seragam abu-abu (0% piksel berbeda): view akar menggambar kosong saat keadaan collapsed.

## v0.22
- Semua method di `host-interfaces/` (71) jadi `default` dengan nilai kembalian netral.
- Marker `hypercc_oncreate` dihapus otomatis saat part B mulai (sekali jalan; `hypercc_repeat` di folder files untuk mengulang).
- Bila render pertama kosong (<1%), `showPanel(false,false)` dipanggil lalu digambar lagi ke `hypercc_render2.png`.
