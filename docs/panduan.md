# Panduan Opt Mobileku

Detail instalasi, pengaman, dan izin. Ringkasannya ada di
[README](../README.md); pertanyaan umum di [FAQ](faq.md).

## Prasyarat

- Android 8.0 ke atas (minSdk 26).
- Aplikasi **Shizuku** resmi terpasang dan aktif. Opt Mobileku tidak
  bisa bekerja tanpanya dan tidak menggantikannya. Pasang Shizuku dari
  sumber resminya (Play Store atau rilis GitHub RikkaApps), jangan dari
  situs APK pihak ketiga.
- Pairing debugging nirkabel butuh Android 11 ke atas. Android 8–10
  hanya bisa memulai Shizuku lewat PC (ADB) atau root; ikuti panduan
  resmi Shizuku untuk jalur PC.
- Sesudah HP restart, Shizuku tanpa root mati dan harus diaktifkan
  ulang. Itu batas Shizuku, bukan bug Opt Mobileku. Bila Shizuku sering
  mati sendiri, setel baterai Shizuku ke "Tanpa batasan" dan kunci
  Shizuku di layar aplikasi terakhir.

## Instalasi

1. Unduh APK Opt Mobileku dari halaman
   [Releases](https://github.com/qioceky/optmobileku/releases) dan
   pasang. Android akan meminta izin memasang dari sumber ini; itu
   normal untuk APK di luar Play Store. Memasang menimpa versi lama
   aman karena signer-nya sama.
2. Di Shizuku, pilih mulai lewat **debugging nirkabel**. Aktifkan opsi
   pengembang dan debugging nirkabel bila diminta, pasangkan dengan
   kode pairing yang ditampilkan, lalu ketuk **Mulai** sampai
   statusnya berjalan. Langkah rinci per merek (Infinix/Tecno/itel,
   Xiaomi, Samsung, Oppo/Realme/OnePlus, Vivo/iQOO, Pixel/AOSP) ada di
   tab Info aplikasi.
3. Buka Opt Mobileku dan setujui permintaan izin Shizuku.
4. Coba dulu satu preset, lalu **Pulihkan Semua**, sebelum mengubah
   yang lain. Tanpa Shizuku aktif, aplikasi berjalan mode lihat saja:
   daftar dan panduan tetap bisa ditelusuri, tombol pengubah dimatikan
   daripada pura-pura jalan.

## Pengaman: snapshot & Pulihkan Semua

Sebelum pengaturan pertama kali diubah, nilai asalnya dicatat ke snapshot
lokal. Gagal membaca nilai asal membatalkan perubahan demi keamanan,
bukan dicatat sebagai "tidak ada". Snapshot ditulis atomik dengan
berkas cadangan; berkas korup dikarantina dan perubahan baru diblokir
sampai kamu memilih jalan keluarnya dengan sadar. Setiap penulisan
terverifikasi: bila HP mengabaikan sebuah pengaturan, aplikasi bilang
terus terang, bukan mengklaim berhasil.

**Pulihkan Semua** mengembalikan pengaturan yang nilai asalnya tercatat
(animasi, baterai, DNS Pribadi, pemindaian Wi-Fi, font, refresh, kunci tersembunyi,
penghemat data, `wm density`/`size`) ke nilai asal, dengan hasil per
butir. Di luar cakupannya: profil per aplikasi (lepas lewat tab
Aplikasi), pangkas cache dan optimasi ART/compile (tidak bisa
dibatalkan), serta aplikasi yang dinonaktifkan/dicopot (pulihkan lewat
tab Aplikasi).

Aplikasi inti sistem dan peran kritis aktif (launcher, keyboard,
dialer, SMS/browser bawaan, WebView, aksesibilitas, admin perangkat,
VPN always-on, Shizuku, Opt Mobileku sendiri) dilindungi di lapisan
inti: aksi membatasi/menghapus ditolak, bukan hanya disembunyikan.
Semua aksi hanya menyasar profil utama (user 0); profil kerja, Private
Space, Secure Folder, ruang kedua, dan aplikasi kloning di luar
sasaran.

Data lokal tidak ikut backup Android. Ekspor cadangan berkas dari tab
Info sebelum ganti HP atau mencopot aplikasi. Berkas cadangan berisi
daftar aplikasi berprofil dan nilai asal pengaturan; simpan seperti data
pribadi.

## Izin

- Izin API Shizuku (`rikka.shizuku.manager.permission.API_V23`).
- `QUERY_ALL_PACKAGES`, inti tab Aplikasi dan pemindai menu
  tersembunyi; dinyatakan terbuka di sini dan di tab Info.
- **Tanpa izin INTERNET**, tanpa iklan, tanpa analytics. Daftar
  aplikasi, snapshot, dan log tidak dikirim ke mana pun.
- Ukuran data/cache per aplikasi hanya terbaca bila kamu sendiri
  memberi "Akses penggunaan" ke Opt Mobileku di Pengaturan Android.
  Aplikasi ini tidak mendeklarasikan izin statistik penggunaan dan
  tidak memintanya diam-diam; tanpa akses itu angkanya ditampilkan
  "tidak diketahui".

## Build

Build rilis lewat GitHub Actions (`.github/workflows/build.yml`):
keystore tetap dipulihkan dari secret repo, APK release dibangun lalu
diverifikasi dengan `apksigner` resmi. Sidik jari penanda tangan harus
sama dengan keystore yang di-pin:

- Signer SHA-256: `A34A3196F98848AF36A5EC8A217E5E69189FADE495A21084C21AAEA84267764D`
- Package: `id.optmobileku`
- compileSdk/targetSdk 35, minSdk 26, Kotlin + Jetpack Compose.

Rancangan dan catatan keputusan ada di [`RANCANGAN.md`](../RANCANGAN.md).
