# Probe v0.6 (Poco F1, MIUI 12.0.3): kelas framework MIUI yang hilang

Dari 24 kelas yang dirujuk plugin, **7 tidak ada** di perangkat: `com.miui.misight.MiEvent`, `com.miui.misight.MiSight`, `com.xiaomi.mimotion.MimotionUtils`,
`miui.app.IFreeformCallback$Stub`, `miui.app.MiuiFreeFormManager`, `miui.app.MiuiFreeFormManager$MiuiFreeFormStackInfo`, `miui.util.DeviceLevel`.
17 lainnya ada (`miui.os.Build`, `HapticFeedbackUtil`, `ThemeResources`, `SecurityManager`, `TelephonyManager(Ex)`, dst).

Bagian B tidak berjalan: `hypercc_inflight` masih ada dari percobaan sebelumnya (pengaman bekerja sesuai desain). Hapus lalu ulang.

## v0.7
- Shim untuk ketujuh kelas di `host-shims/`, anggotanya dari `data/fw_refs.json`. Asumsi yang belum teruji: method `MiSight`, `MimotionUtils`, `MiuiFreeFormManager`, `DeviceLevel` bersifat static;
  `MiEvent` dan `MiuiFreeFormStackInfo` instance; nilai bawaan "fitur tidak didukung" (false/0).
- `FwCheck`: memeriksa **setiap** field, method, dan konstruktor yang dirujuk plugin pada 17 kelas yang ada (79 baris di `FwRefs.java`, dibuat oleh `tools/genfwcheck.py`).
  Keluaran: baris `FWM <kelas> <F|M> <nama> <deskriptor> -> MISSING/RETURN differs` dan ringkasan `FWM members checked ..., problems: N`.
  Anggota yang hilang di kelas yang sudah ada **tidak bisa** diperbaiki dengan shim (kelas asli menang), perlu hook atau pembungkus; laporan ini menentukan seberapa banyak.
