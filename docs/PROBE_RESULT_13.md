# Probe v0.17 hasil (Poco F1, MIUI 12.0.3) dan perubahan v0.18

## Hasil v0.17
- SystemUI **tidak mati lagi**. Guard bekerja: `getNetId()` dan `unregisterReceiver` ditelan (`GUARD swallowed ...`), `onCreate` selesai, `onDestroy` selesai, `part B finished`.
- Kegagalan baru di `getControlCenterContent`: `InflateException ... layout/control_center line #10 ... miuix.recyclerview.widget.RecyclerView cannot be cast to miuix.recyclerview.widget.RecyclerView`
  (`CustomizerPanelBinding.bind`). Kelas yang sama dimuat dua kali oleh loader berbeda.
- Penyebab: `LayoutInflater.sConstructorMap` (cache konstruktor view, global per proses) diisi SystemUI dengan `RecyclerView` miliknya. `verifyClassLoader` menerima konstruktor dari loader
  *induk*, dan loader SystemUI adalah induk loader plugin yang child-first, jadi plugin menerima kelas SystemUI padahal kodenya mengharapkan salinan sendiri.

## v0.18
- `purgeInflaterCache(cl)` membuang entri cache yang kelasnya berbeda dari yang di-resolve loader plugin. Dipanggil di setiap `getSystemService(LAYOUT_INFLATER_SERVICE)` milik `PluginContext`
  dan sekali sebelum `getControlCenterContent` (`B inflater cache purged: N entries`).
