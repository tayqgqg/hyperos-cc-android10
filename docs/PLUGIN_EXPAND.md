# Gerakan buka/tutup plugin (MIUISystemUIPlugin 17.1.5)

Hasil membaca bytecode `ControlCenterExpandController` dan `MainPanelTouchController.handleMotionEvent`.
Satu-satunya pemanggil `onExpandChange`, `onExpandFinish`, dan `onExpandCancel` adalah `MainPanelTouchController` (gestur tutup milik plugin sendiri).

## Urutan panggilan plugin saat jari bergerak

| Kejadian | Panggilan |
|---|---|
| ACTION_MOVE (gestur vertikal diterima) | window lifecycle -> `STARTED`, lalu `onExpandChange(rawY - lastY, 0f, false)` |
| ACTION_UP (setelah menggeser) | `onExpandChange(rawY - lastY, rawY - initY, true)`, lalu `onExpandFinish(velocityY)` |
| ACTION_CANCEL | `onExpandFinish(velocityY)` |
| gestur jadi horizontal | `onExpandCancel()` |

## Apa yang dilakukan `onExpandChange(delta, total, fromTouch)`

1. `dragState = 3`.
2. Kalau `pendingState == 0 && windowLayoutFinished` (atau `lowEndAnim`): `expandHeight += delta`, lalu `notifyExpandHeightChanged`.
3. `progress = clamp(expandHeight, 0, ExpandThresh) / ExpandThresh`. Di log perangkat `ExpandThresh = 200.0`.
4. `expansionAnimator.setExpandProgress(progress)` (animasi Folme, lifecycle `STARTED`).
5. `Appearance = expandHeight >= ExpandThresh`. Saat berubah: `SpreadRowsAnimator.changeVisible(...)` dan `notifyAppearanceChanged`.
6. `SpreadRowsAnimator.changeExpand(expandHeight, ..., false, true)`: baris tile mengikuti tinggi.
7. `BlurController.setBlurRatio(progress)`.
8. `setTracking(true)`.

## `onExpandFinish(velocity)`

`dragState = 0`; `expandHeight = Appearance ? ExpandThresh : 0`; `SpreadRowsAnimator.changeExpand(height, target, true, true)` (animasi lepas jari);
`BlurController.showBlur(Appearance, ...)`; `setExpandProgress` animasi ke 1 atau 0; `setTracking(false)`.

## Kenapa state bisa macet di EXPANDING

`setTracking(false)` memanggil `handleAnimFinish()`. Window baru dilaporkan `RESUMED` / `CREATED` kalau semuanya benar:
`tracking == false`, `dragState == 0`, lifecycle `BlurController` dan `expansionAnimator` sudah `CREATED`, dan `SecondaryPanelRouter` idle.
Kalau `onExpandChange` dipanggil tanpa `onExpandFinish` sesudahnya, `tracking` tetap true dan state macet.
`showPanel(false, true)` mengulang urutan ini tanpa animasi dan dipakai sebagai pemulihan.

## Pemakaian di modul (v0.39.46)

Gestur tutup, dan sejak v0.39.47 juga gestur buka (`showPanel(false, true)` dulu, lalu tinggi diturunkan setelah `EXPANDED`; matikan dengan `hypercc_nopluginopen`). Tinggi plugin = `progress_kita * ExpandThresh`, jadi tile, blur, dan fade jendela bergerak bersama.
Saat lepas jari, `Appearance` disamakan dengan keputusan kita (tutup: `expandHeight < ExpandThresh`; tetap: `expandHeight = ExpandThresh`), lalu `onExpandFinish(vy)`.
Kalau tinggi plugin tidak mengikuti perubahan, drag memakai fade jendela saja dan log menulis `PLUGINDRAG height did not follow`.

`windowLayoutFinished` hanya menjadi true lewat `onGlobalLayout` (listener dipasang di `onStart`, di-reset di `onStop`). Drag buka menunggu flag ini.

v0.39.49: drag buka juga menunggu `pendingState == 0`. Selama menunggu log menulis `PLUGINOPEN wait` beserta nilai `pendingState`, `windowLayoutFinished`, dan `dragState`.

v0.39.50: drag plugin dimatikan secara default (aktifkan dengan `hypercc_plugindrag`). Rekaman layar v0.39.49: di bawah `ExpandThresh` semua baris tile disembunyikan, panel tampak kosong selama jari ditahan.

v0.39.51: baris tile hilang karena `onExpandChange` memanggil `changeVisible(false)` saat `Appearance` berubah. Modul memanggil `changeItemVisible(true, false, false)` sesudahnya, dan mengembalikannya saat jendela dilepas. Masih opt-in (`hypercc_plugindrag`), belum diuji di perangkat.
