# Hasil probe v0.3 / Stage 2 (Poco F1, MIUI 12.0.3, Android 10, uid 1000)

| Pengukuran | Pass 1 (tanpa jembatan) | Pass 2 (dengan stub interface) |
|---|---|---|
| Interface host terlihat | 1/17 | **17/17** |
| Kelas control center termuat | 699 / 1087 | **1081 / 1087** |
| Gagal | 388 | **6** |
| `MiuiControlCenter` (entry) | gagal | **termuat**, extends `PluginBase`, implements `ControlCenterPlugin` + `LifecycleOwner`, 14 method |

Hipotesis terbukti: hampir seluruh kegagalan berasal dari 16 interface host yang hilang.

## 6 kelas yang masih gagal
- 3 celah di luar interface: `android.net.VpnManager` (API 31), `com.miui.misight.MiEvent` (framework MIUI baru),
  `KeyguardManager$KeyguardLockedStateListener` (API 35, 2 kelas)
- 2 `ClassNotFoundException` pada kelas plugin berobfuscasi (`devicecenter.entry.a`, `devicecontrol.b`): kemungkinan akibat turunan dari celah di atas
- v0.4 menambah shim kosong `VpnManager` dan `MiEvent` (`host-shims/`). Listener keyguard belum di-shim (nested class milik framework, perlu dex terpisah);
  hanya 2 kelas terdampak dan pemanggilnya kemungkinan dijaga cek SDK.

## Yang belum terbukti
Memuat kelas tidak sama dengan menjalankannya. `ExpandState` di stub masih interface kosong, dan tanda tangan
`ControlCenterPlugin`/`ControlCenterContent` masih INFERRED. v0.4 (Stage 3) memeriksanya lewat refleksi, tanpa menjalankan apa pun.
