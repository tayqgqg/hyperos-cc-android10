# Log Vector 21:14 (probe v0.5, percobaan bagian B)

- Proses SystemUI 19573: probe mulai 21:14:20, pass 2 1087/1087 termuat, Stage 3 berjalan sampai `PanelExpandController ... contract check ok=7`
  pada 21:14:22.104, lalu **tidak ada baris lagi**: tidak ada `=== end ===`, tidak ada `contract scan crashed`, tidak ada `part B marker present=...`, tidak ada Stage 4.
- Tidak ada bukti crash: tidak ada proses SystemUI baru di log Vector setelahnya, ANR kosong, dmesg tidak mencatat SystemUI mati.
- Jadi **bagian B belum pernah berjalan** di capture ini, dan penyebab thread probe berhenti belum diketahui (macet atau proses dimatikan dari luar).
  Pada run sebelumnya (21:10, pid 18013) Stage 3 dan bagian A selesai normal, jadi ini tidak konsisten.
- Catatan: ada `handleLoadPackage` kedua di pid yang sama (21:14:12) dengan `ClassNotFoundException: SystemUIApplication`; tidak berbahaya (penjaga `started` mencegah probe ganda).
- Tindak lanjut v0.5.1: watchdog dan melewati scan Stage 3 saat bagian B diminta.
