# hyperos-cc-android10

Upaya membawa control center ala iOS/HyperOS (plugin `MIUISystemUIPlugin` 17.1.5) ke SystemUI MIUI berbasis Android 10.

**Status: v0.39.14 "live": panel plugin dibuka dengan swipe di status bar kanan (mode eksperimen, marker `hypercc_live`); tile nyata, kartu media dan slider tampil, slider kecerahan/volume mulai disambungkan ke sistem. Lihat `docs/PROBE_RESULT_20.md`.**

## Isi

- `docs/FEASIBILITY.md` hasil audit, arsitektur yang disarankan, status per fase
- `tools/` skrip audit (`run_audit.sh`), ekstraktor referensi dex, pembuat stub
- `data/` hasil audit mentah (`framework_result.tsv`, `host_surface.json`; `plugin_refs.json` dibuat ulang oleh skrip)
- `host-interfaces/` stub interface `com.android.systemui.plugins.miui.*` yang dibutuhkan plugin (`build.sh` untuk cek kompilasi)
- `host-shims/` placeholder kelas framework yang tidak ada di Android 10 (`VpnManager`, `MiEvent`, `KeyguardLockedStateListener`)
- `host-overrides/` pengganti anggota yang hilang pada kelas framework yang sudah ada (`HapticFeedbackUtil`, `TypefaceUtils`), dimuat child-first oleh `OverrideLoader`
- `loader-module/` modul Vector Stage 1 (probe) dan `magisk/` pembuat modul payload plugin; lihat `docs/STAGE1.md`
- `.github/workflows/ci.yml` CI: kompilasi stub; audit ulang bila APK ada di `inputs/`

## Menjalankan ulang audit

```bash
# letakkan APK (tidak di-commit) di inputs/
cp MIUISystemUIPlugin.apk MiuiSystemUI.apk inputs/
./tools/run_audit.sh
./host-interfaces/build.sh
```

Butuh python3, JDK 17+, curl. `android.jar` API 29/34 diunduh otomatis dari `Sable/android-platforms`.

## Catatan

APK Xiaomi tidak disertakan di repo ini. Jangan commit APK ke repo publik.
