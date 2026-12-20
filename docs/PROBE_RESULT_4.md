# Hasil probe v0.5 / Stage 4 bagian A (Poco F1, MIUI 12.0.3, Android 10)

| | Hasil |
|---|---|
| Kelas control center termuat (dengan jembatan) | **1087/1087**, tidak ada kelas luar yang hilang |
| `Resources` dari APK plugin lewat `addAssetPath` | **ok** (cookie 12); resource anim, attr, layout, drawable, raw, dst terbaca dengan package `miui.systemui.plugin` |
| Instansiasi `MiuiControlCenter` (konstruktor) | **ok** |
| Bagian B (`onCreate`) | belum dijalankan (penanda tidak ada) |

## Kontrak terkonfirmasi lewat bridge method
`ControlCenterWindowViewController` memiliki bridge `View getContentView()` dan `PanelExpandController getExpandController()`,
jadi `ControlCenterContent` mendeklarasikan keduanya. Stub sudah ditambah. `getPanelBorder()` (`android.util.Pair`) tidak punya bridge, belum terkonfirmasi.

## ExpandState
`getExpandState()` di implementasi mengembalikan tipe `ControlCenterContent$ExpandState` itu sendiri dan tidak ada kelas plugin yang mengimplementasikannya,
jadi nilainya dibuat host. Bentuk aslinya (enum atau kelas) masih belum diketahui; bagian B akan mencetak kelas nilai yang dikembalikan.
