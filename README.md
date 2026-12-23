<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.png">
  <img src="docs/assets/banner-light.png" alt="Opt Mobileku — HP ringan, tanpa root" width="860">
</picture>

[![Rilis terbaru](https://img.shields.io/github/v/release/qioceky/optmobileku?style=flat-square&color=FFD02E&labelColor=191713&label=rilis)](https://github.com/qioceky/optmobileku/releases/latest)
[![Unduhan](https://img.shields.io/github/downloads/qioceky/optmobileku/total?style=flat-square&color=FFD02E&labelColor=191713&label=unduhan)](https://github.com/qioceky/optmobileku/releases)
[![Lisensi MIT](https://img.shields.io/badge/lisensi-MIT-191713?style=flat-square&labelColor=191713)](LICENSE)

### [Unduh APK rilis terbaru](https://github.com/qioceky/optmobileku/releases/latest)

[Fitur](#fitur) · [Kenapa aman](#kenapa-aman) · [Mulai](#mulai) · [Panduan](docs/panduan.md) · [FAQ](docs/faq.md) · [English](README.en.md)

</div>

**Optimasi dan debloat Android lewat [Shizuku](https://shizuku.rikka.app/),
tanpa root.** Preset performa, bloatware, Doze, dan animasi diatur dari
satu aplikasi. Setiap perubahan mencatat nilai asalnya dulu, jadi selalu
ada jalan pulang.

| Tanpa root | Tanpa iklan | Tanpa izin internet | Bisa dipulihkan |
|---|---|---|---|
| Cukup Shizuku, tanpa unlock bootloader | Tanpa akun, tanpa pelacak | Aplikasi tidak bisa online sama sekali | Snapshot + Pulihkan Semua |

<div align="center">
<img src="docs/assets/pratinjau-aplikasi-mockup.png" alt="Pratinjau Beranda, Aplikasi, dan Terminal (mockup)" width="860">
<br>
<sub>Mockup antarmuka saat ini, bukan screenshot aplikasi.</sub>
</div>

## Fitur

| | |
|---|---|
| **Preset & sesi sementara** — Hemat, Seimbang, Performa sekali ketuk, atau sesi 30/60/120 menit yang pulih otomatis | **Aplikasi & bloatware** — batch, bekukan, batasi data latar, copot aplikasi sistem (bisa dipulihkan), rekomendasi jarang dipakai |
| **Optimasi manual** — animasi, baterai & Doze, DNS Pribadi, refresh rate, Game Mode, kenyamanan layar, pangkas cache terpilih terukur | **Izin & kesehatan** — audit izin privasi dan izin khusus (overlay, alarm persis, pasang aplikasi), laporan kesehatan |
| **Kunci tersembunyi** — pindai kunci pengaturan dan menu rahasia perangkat | **Terminal shell** — perintah Shizuku dengan konfirmasi destruktif dan log teredaksi |
| **Cadangan berkas** — ekspor/impor snapshot + profil, berchecksum, pratinjau sebelum impor | **Kemampuan HP ini** — matriks kompatibilitas perangkat + ekspor laporan teredaksi, dan pemeriksa APK unduhan |

Antarmuka Bahasa Indonesia/English, mengikuti bahasa sistem atau
pilihanmu di Lainnya > Bahasa.

## Kenapa aman

- **Nilai asal dicatat dulu.** Gagal membacanya membatalkan perubahan,
  dan setiap penulisan dibaca balik agar kegagalan tidak diklaim berhasil.
- **Pulihkan Semua jujur soal cakupan.** Pengaturan tercatat kembali ke
  nilai asal; profil aplikasi, cache terpangkas, dan aplikasi tercopot
  dipulihkan lewat jalurnya masing-masing. Jurnal urungkan menutup sisanya.
- **Aplikasi inti dilindungi.** Peran kritis aktif tidak bisa dicopot,
  dan semua aksi hanya menyasar profil utama.

Rinciannya di [panduan](docs/panduan.md#pengaman-snapshot--pulihkan-semua),
batas jujurnya di [FAQ](docs/faq.md).

## Mulai

Syarat: Android 8.0 ke atas dan aplikasi Shizuku resmi. Debugging
nirkabel butuh Android 11+; di bawah itu Shizuku diaktifkan lewat ADB.

1. Unduh APK dari [rilis terbaru](https://github.com/qioceky/optmobileku/releases/latest), lalu pasang.
2. Pasang [Shizuku](https://shizuku.rikka.app/) dan aktifkan lewat debugging nirkabel atau ADB.
3. Buka Opt Mobileku, setujui permintaan izin Shizuku.
4. Coba satu preset, lalu Pulihkan Semua, sebelum mengubah yang lain.

Sesudah HP restart, Shizuku tanpa root mati dan perlu diaktifkan ulang.
Aplikasi akan mengingatkan dan menawarkan menerapkan ulang pengaturanmu.
Panduan per merek ada di tab Info dan [docs/panduan.md](docs/panduan.md).

## Dokumentasi

[Panduan](docs/panduan.md) · [FAQ](docs/faq.md) ·
[Rancangan](RANCANGAN.md) · [English](README.en.md)

## Lisensi

[MIT](LICENSE) © 2026 xeyaro. Ikon Font Awesome Free 6.5.2
(CC BY 4.0, fontawesome.com), font SIL OFL 1.1.
