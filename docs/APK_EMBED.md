# Versi APK: modul tertanam di MiuiSystemUI

Catatan untuk `MiuiSystemUI.apk` yang sudah dimodifikasi. File APK dan JAR-nya tidak disertakan di repo.

## Susunan

| Bagian di APK | Isi |
|---|---|
| `miui.external.Application.attachBaseContext` | Memanggil `hcc.Loader.boot` |
| `classes2.dex` | `hcc.Loader` dan Pine (hook tanpa Xposed) |
| `assets/hcc/module.apk` | Modul HyperCC |
| `assets/hcc/plugin.apk` | Plugin control center |
| `lib/*/libpine.so` | Library native Pine |

Saat SystemUI mulai, pemuat mengekstrak modul dan plugin ke `/data/user_de/0/com.android.systemui/files/hcc/`.
Modul Magisk "HyperCC plugin payload" tidak diperlukan. Jangan aktifkan modul HyperCC terpisah di Vector, supaya tidak termuat dua kali.

## Perubahan dibanding v5

- **v6**: `ControlPanelWindowView.dispatchTouchEvent` menelan sentuhan tanpa membuka apa pun, dan `expandPanel` dikosongkan.
- **v7**: kelas `id.hyperoscc.probe.Credit` di modul menambah tulisan di bawah tombol Edit (`qs_customize_button`).
- **v8**: link menjadi `https://t.me/aarsyah?profile`.

## services.jar (opsional)

Pemeriksaan "Persistent apps are not updateable" di `PackageManagerService` dilewati, supaya pembaruan SystemUI bisa dicoba dengan `pm install -r`. Belum dites di perangkat.

## Pasang

1. Backup `MiuiSystemUI.apk` asli di tempat yang bisa diakses dari recovery.
2. Ganti APK di lokasi aslinya, izin 644.
3. Reboot.

Mengganti APK sistem yang dimodifikasi butuh pemeriksaan tanda tangan yang sudah dilonggarkan. Risiko bootloop ditanggung sendiri.

## Penanda pemuat

Semua di `/data/user_de/0/com.android.systemui/files/`.

| File | Fungsi |
|---|---|
| `hcc_off` | Mematikan pemuat seluruhnya. |
| `hcc_nolive` | Mencegah pemuat menyalakan mode live lagi. |
| `hcc_boot` | Hitungan start yang belum selesai. Pada 3, pemuat berhenti. Kembali 0 setelah SystemUI bertahan 2 menit. |
| `hcc_pm_init` | Tanda bahwa menu daya diperluas sudah dinyalakan sekali. |

Pemuat membuat `hypercc_live` di setiap start, jadi menghapus file itu saja tidak cukup. Untuk mematikan panel:

```bash
F=/data/user_de/0/com.android.systemui/files
su -c "touch $F/hcc_off"
su -c "killall com.android.systemui"
```

Mulai v6, saat pemuat mati tarikan dari kanan status bar tidak membuka apa pun. Notifikasi dari kiri tetap jalan.
