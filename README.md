<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.png">
  <img src="docs/assets/banner-light.png" alt="Opt Mobileku — HP ringan, tanpa root" width="860">
</picture>

[![Rilis terbaru](https://img.shields.io/github/v/release/qioceky/optmobileku?color=FFD02E&labelColor=161616&label=rilis)](https://github.com/qioceky/optmobileku/releases/latest)
[![Unduhan](https://img.shields.io/github/downloads/qioceky/optmobileku/total?color=FFD02E&labelColor=161616&label=unduhan)](https://github.com/qioceky/optmobileku/releases)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-161616?labelColor=161616)](#mulai)
[![Lisensi MIT](https://img.shields.io/badge/lisensi-MIT-161616?labelColor=161616)](LICENSE)

### [⬇ Unduh APK rilis terbaru](https://github.com/qioceky/optmobileku/releases/latest)

[Fitur](#fitur) · [Mulai](#mulai) · [Panduan](docs/panduan.md) · [FAQ](docs/faq.md) · [English](README.en.md)

</div>

Opt Mobileku mengatur preset performa, bloatware, Doze, dan skala animasi
lewat [Shizuku](https://shizuku.rikka.app/), hal-hal yang biasanya butuh
root, di sini tanpa root dan tanpa iklan. Setiap perubahan dicatat nilai
asalnya lebih dulu, jadi **Pulihkan Semua** mengembalikan pengaturan yang
tercatat ke nilai asalnya; profil aplikasi, cache yang sudah dipangkas,
dan aplikasi tercopot dipulihkan lewat jalurnya masing-masing.
Aplikasinya tidak punya izin internet sama sekali, dan antarmukanya
Bahasa Indonesia/English mengikuti bahasa sistem atau pilihanmu di
Lainnya > Bahasa.

<div align="center">
<img src="docs/assets/pratinjau-kuning-mockup.png" alt="Pratinjau tema Kuning Dirapikan (mockup)" width="320">
<br>
<sub>Pratinjau tema Kuning Dirapikan (mockup), bukan screenshot aplikasi.</sub>
</div>

## Fitur

- **Preset sekali ketuk** Hemat, Seimbang, Performa dengan pratinjau isi perubahan, plus tile Quick Settings.
- **Snapshot + Pulihkan Semua** yang jujur soal cakupannya, ditambah jurnal urungkan aksi terakhir.
- **Aplikasi & bloatware**: batch multi-pilih, bekukan, batasi data latar, nonaktifkan, copot aplikasi sistem dari profil utama (bisa dipulihkan); label risiko per aplikasi dan pulihkan massal.
- **Optimasi manual**: animasi, baterai dan Doze, DNS Pribadi, refresh rate, Game Mode, kenyamanan layar, kompilasi profil kecepatan, pangkas cache.
- **Izin privasi & laporan kesehatan** per aplikasi, berpagar dan ikut snapshot.
- **Tab Rahasia**: pindai kunci pengaturan dan menu tersembunyi, ikut snapshot.
- **Terminal shell Shizuku** dengan konfirmasi perintah destruktif dan log eksekusi teredaksi yang bisa diekspor. Bila user-service gagal start, aplikasi beralih ke mode proses langsung yang terbukti jalan di perangkat nyata.
- **Cadangan berkas**: ekspor/impor snapshot plus profil, berchecksum, dengan pratinjau sebelum impor.
- **Pengumuman update manual** dari tab Info dan pemeriksa APK unduhan (package, tanda tangan, versi) sebelum dipasang.
- Tema tunggal Kuning Dirapikan, navbar kapsul melayang. Tanpa iklan, tanpa akun, tanpa izin internet.

## Mulai

1. Unduh APK dari [rilis terbaru](https://github.com/qioceky/optmobileku/releases/latest) dan pasang (Android 8.0 ke atas).
2. Pasang Shizuku resmi, aktifkan lewat debugging nirkabel (Android 11+) atau ADB dari PC.
3. Buka Opt Mobileku, setujui permintaan izin Shizuku.
4. Coba satu preset, lalu Pulihkan Semua, sebelum mengubah yang lain.

Sesudah HP restart, Shizuku tanpa root mati dan perlu diaktifkan ulang;
aplikasi akan mengingatkan dan menawarkan menerapkan ulang pengaturanmu.
Panduan per merek ada di tab Info dan di [docs/panduan.md](docs/panduan.md).

## Pengaman

Nilai asal dicatat sebelum pengaturan diubah; gagal membacanya membatalkan
perubahan, dan setiap penulisan dibaca balik supaya kegagalan tidak
diklaim berhasil. Aplikasi inti dan peran kritis dilindungi, semua aksi
hanya menyasar profil utama. Rinciannya di
[panduan](docs/panduan.md#pengaman-snapshot--pulihkan-semua), batas
jujurnya di [FAQ](docs/faq.md).

## Dokumentasi

- [Panduan](docs/panduan.md): prasyarat, instalasi, pengaman, izin, build.
- [FAQ](docs/faq.md): keamanan, Shizuku, batas yang tidak bisa dilakukan.
- [RANCANGAN.md](RANCANGAN.md): rancangan dan catatan keputusan.
- [English](README.en.md)

Status: v1.3.1 memperbaiki crash v1.3.0; v1.3.0 memakai ikon Font Awesome di semua permukaan, teks ID/EN
lebih pendek, dan baris/kartu/chip lebih rapi; v1.2.1 menyeragamkan ikon dan kolom;
v1.2.0 membuat tampilan lebih lega; v1.1.1 memperbaiki navbar; v1.0.4 menambah mode proses langsung Shizuku.

## Lisensi

[MIT](LICENSE) © 2026 xeyaro. Ikon: Font Awesome Free 6.5.2
(CC BY 4.0, fontawesome.com); font SIL OFL 1.1.
