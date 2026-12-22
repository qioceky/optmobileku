<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.svg">
  <img src="docs/assets/banner-light.svg" alt="Opt Mobileku" width="720">
</picture>

# Opt Mobileku

**HP ringan, tanpa root.**

[![Rilis](https://img.shields.io/github/v/release/qioceky/optmobileku?color=FFD02E&labelColor=161616&label=rilis)](https://github.com/qioceky/optmobileku/releases/latest)
[![Lisensi MIT](https://img.shields.io/badge/lisensi-MIT-161616?labelColor=161616)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-161616?labelColor=161616)](#mulai)

[Fitur](#fitur) · [Mulai](#mulai) · [Panduan](docs/panduan.md) · [FAQ](docs/faq.md) · [English](README.en.md)

</div>

Opt Mobileku mengatur preset performa, bloatware, Doze, dan skala animasi
lewat [Shizuku](https://shizuku.rikka.app/) — hal-hal yang biasanya butuh
root, di sini tanpa root dan tanpa iklan. Setiap perubahan dicatat nilai
asalnya lebih dulu, jadi **Pulihkan Semua** mengembalikan pengaturan yang
tercatat ke nilai asalnya. Profil aplikasi, cache yang sudah dipangkas,
dan aplikasi yang dicopot dipulihkan lewat jalurnya masing-masing.
Aplikasinya tidak punya izin internet sama sekali. Antarmuka Bahasa
Indonesia/English mengikuti bahasa sistem, bisa diganti di Lainnya > Bahasa.

<div align="center">
<img src="docs/assets/pratinjau-kuning-mockup.png" alt="Pratinjau tema Kuning Dirapikan (mockup)" width="380">
<br>
<sub>Pratinjau tema Kuning Dirapikan (mockup), bukan screenshot aplikasi.</sub>
</div>

## Fitur

- Preset Hemat, Seimbang, Performa dengan pratinjau isi perubahan, plus tile Quick Settings.
- Snapshot nilai asal dan Pulihkan Semua yang jujur soal cakupannya.
- Aplikasi dan bloatware: bekukan, batasi, nonaktifkan, copot aplikasi sistem dari profil utama (bisa dipulihkan); aplikasi pengguna dicopot lewat Pengaturan Android. Label risiko per aplikasi, pulihkan massal.
- Optimasi manual: animasi, baterai dan Doze, DNS Pribadi, refresh rate, kompilasi profil kecepatan, pangkas cache.
- Tab Rahasia: pindai kunci pengaturan dan menu tersembunyi, berpagar dan ikut snapshot.
- Terminal shell Shizuku dengan konfirmasi perintah destruktif, log eksekusi teredaksi yang bisa diekspor.
- Cadangan berkas: ekspor dan impor snapshot plus profil, berchecksum, dengan pratinjau sebelum impor.
- Bahasa Indonesia/English, cek update manual dari tab Info, dan pemeriksa APK unduhan (package, tanda tangan, versi) sebelum dipasang.
- Tampilan premium tema tunggal Kuning Dirapikan, navbar kapsul melayang. Tanpa iklan, tanpa akun, tanpa izin internet.

## Mulai

1. Unduh APK dari [rilis terbaru](https://github.com/qioceky/optmobileku/releases/latest) dan pasang (Android 8.0 ke atas).
2. Pasang Shizuku resmi, aktifkan lewat debugging nirkabel (Android 11+) atau ADB dari PC.
3. Buka Opt Mobileku, setujui permintaan izin Shizuku.
4. Coba satu preset, lalu Pulihkan Semua, sebelum mengubah yang lain.

Sesudah HP restart, Shizuku tanpa root mati dan perlu diaktifkan ulang.
Itu batas Shizuku, bukan bug. Panduan per merek ada di tab Info aplikasi
dan di [docs/panduan.md](docs/panduan.md).

## Pengaman

Nilai asal dicatat sebelum pengaturan diubah; gagal membacanya membatalkan
perubahan, dan setiap penulisan terverifikasi supaya kegagalan tidak
diklaim berhasil. Aplikasi inti dan peran kritis dilindungi, semua aksi
hanya menyasar profil utama. Rinciannya di [panduan](docs/panduan.md#pengaman-snapshot--pulihkan-semua), batas jujurnya di [FAQ](docs/faq.md).

## Dokumentasi

- [Panduan](docs/panduan.md): prasyarat, instalasi, pengaman, izin, build.
- [FAQ](docs/faq.md): keamanan, Shizuku, batas yang tidak bisa dilakukan.
- [RANCANGAN.md](RANCANGAN.md): rancangan dan catatan keputusan.
- [English](README.en.md)

Status: v1.0.1 memperbaiki sambungan service shell Shizuku;
v1.0.0 menambah bahasa Indonesia/English, aksi aplikasi massal,
jurnal urungkan, pengingat restart, dan cek update manual; fondasi
snapshot dan keamanan aksi sejak v0.8.0.

## Lisensi

[MIT](LICENSE) © 2026 xeyaro.
