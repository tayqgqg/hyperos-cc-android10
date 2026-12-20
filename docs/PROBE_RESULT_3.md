# Hasil probe v0.4 / Stage 3 (Poco F1, MIUI 12.0.3, Android 10, uid 1000)

## Pemuatan kelas
| | v0.3 | v0.4 (+ shim `VpnManager`, `MiEvent`) |
|---|---|---|
| Termuat | 1081/1087 | **1083/1087** |
| Gagal | 6 | 4: 2x `KeyguardManager$KeyguardLockedStateListener`, 2x `ClassNotFoundException` pada kelas obfuscated (`devicecenter.entry.a`, `devicecontrol.b`) |

Shim bekerja. Sisa kegagalan kemungkinan satu akar (listener keyguard); v0.5 menambah shimnya.

## Kontrak hasil refleksi (tanpa eksekusi)
Stub kita cocok dengan implementasi asli plugin untuk semua interface yang **diimplementasi plugin**:
`ControlCenterPlugin` 1/1, `ControlCenterContent` 11/11, `PanelExpandController` 7/7, `ShadeHeader` 1/1, `MiuiQSTile` 12/12; tidak ada MISSING dan tidak ada return type yang berbeda.

Interface yang **tidak** punya implementer di plugin, artinya **host yang harus menyediakan** (10 buah, bagian inti host bridge):
`ControlCenterHeader`, `ControlCenterSecondary`, `BrightnessControllerBase`, `PluginDumpManager`, `MiuiQSHost`, `IUserTracker`,
`SuperSaveModeController`, `ShadeHeaderController`, `ShadeSwitchController`, `MiuiSecurityController`.
`ToggleSliderBase` dan `Dumpable` adalah marker yang diimplementasi plugin (3 dan 59 kelas); host memanggilnya.

## Siklus hidup plugin
- `MiuiControlCenter`: konstruktor publik tanpa argumen, extends `PluginBase` (abstract, final `onCreate(Context pluginCtx, Context sysuiCtx)` yang memanggil `onCreated()`).
- Dependensi disuntik lewat setter (`BlurUtilsExt`, `MiLinkController`, `KeyboardShortcutKeyController`, `SecurityController`, `ControlCenterWindowViewCreator`, `AutoDensityControllerImpl`, `PluginInstancesRepositoryImpl`): kemungkinan diisi oleh `onCreate`; v0.5 menguji ini.
- Host mengambil UI lewat `getControlCenterContent()` lalu `getContentView()` (`ControlCenterWindowViewImpl`, subtype `View`), dan menggerakkannya dengan `showPanel/hidePanel/handleExpandTouchEvent`.

## Masih terbuka
- `ExpandState` dan `OnExpandChangedListener`: **tidak ada** kelas plugin yang mengimplementasikannya, jadi nilainya berasal dari sisi host atau tipenya lain dari stub.
  v0.5 mencetak `impl sig` (return type asli `getExpandState`) dan bridge method untuk memastikan.
- `getPanelBorder()` di plugin mengembalikan `android.util.Pair` (bukan `kotlin.Pair`); belum jelas apakah termasuk kontrak interface.
