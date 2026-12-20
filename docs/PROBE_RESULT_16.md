# Probe v0.20 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.21

## Hasil v0.20
- **`getControlCenterContent` berhasil**: `ControlCenterWindowViewController`, `getContentView -> ControlCenterWindowViewImpl`. View plugin terbentuk di Android 10 tanpa crash. `part B finished`.
- Guard per controller bekerja. Controller yang gagal di `onCreate` (ditelan, sisanya jalan):
  - `DeviceCenterEntryController`, `DeviceControlsEntryController`: `KeyguardManager.addKeyguardLockedStateListener` (API 33).
  - `QSListController`: `getTiles(...) must not be null`, karena proxy no-op `MiuiQSHost.getTiles()` mengembalikan null.
  - `SecondaryContainerController`: `CommonUtils.setGone` menerima null, karena `ControlCenterSecondary.getSecondaryContainerParent()` mengembalikan null.
- `getExpandState` gagal: `NoSuchFieldError: ControlCenterContent$ExpandState.COLLAPSED`. Stub kita interface kosong; di host ini enum/kelas dengan konstanta statis.
- `mainstack`: tidak ada hang. Plugin ini memuat lapisan tambahan berkelas `com.kashi.*` / `ModsCenter` (nama diobfuskasi) yang ikut jalan di `MainPanelController.updatePanelSize` dan `WordlessModeController`; bukan penyebab kegagalan di atas.

## v0.21
- `ExpandState` jadi enum (`COLLAPSED, EXPANDED, EXPANDING, COLLAPSING`; hanya COLLAPSED yang terkonfirmasi). `DexRefs` membaca field_ids dari dex plugin dan mencetak `DEXREF field ...` untuk `ControlCenterContent$*`, jadi nama konstanta yang benar ada di laporan berikutnya.
- Proxy no-op `PluginDependency`: tipe kembalian koleksi diberi koleksi kosong, `Optional` diberi `Optional.empty()`, tipe `View` diberi instance baru (di-cache).
- Guard juga untuk `dispatchDestroy`.
- Baru: view akar plugin di-measure/layout seukuran layar (tidak dipasang ke window), pohon view dicetak (`B tree`), lalu digambar ke `hypercc_render.png` + persentase piksel non-latar. Matikan dengan file `hypercc_norender`.
