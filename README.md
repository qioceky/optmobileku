# Opt Mobileku

[English](README.en.md) · Bahasa Indonesia

Opt Mobileku adalah aplikasi optimasi Android **tanpa root** lewat
[Shizuku](https://shizuku.rikka.app/) (hak shell/ADB, uid 2000), berbahasa
Indonesia, tanpa iklan, tanpa analytics, dan **tanpa izin INTERNET**.
Semua perubahan hanya terjadi di HP pengguna sendiri dan dicatat di log
lokal.

Versi terkini **v0.8.0**: fondasi snapshot dan keamanan aksi diperkuat,
ditambah ekspor/impor cadangan ke berkas, ukuran aplikasi, compile
speed-profile per aplikasi, diagnosa baterai/Doze baca-saja, pulihkan
massal aplikasi tercopot, dan label bloatware "Umum dicopot". Cocok
untuk debloat Android via Shizuku — menonaktifkan atau mencopot
bloatware tanpa root dengan jalan pulang yang jelas.

## Fitur

- **Preset 1-tap** Hemat / Seimbang / Performa, plus tile Quick Settings
  untuk memutar preset tanpa membuka aplikasi.
- **Optimasi manual**: skala animasi, penghemat baterai, baterai
  adaptif, optimasi ART (`bg-dexopt`), pangkas cache semua aplikasi.
- **Jaringan & tampilan**: DNS Pribadi (Mati / Otomatis / Hostname yang
  kamu isi sendiri), penghemat data global, scan WiFi selalu aktif,
  skala font, refresh rate, serta `wm density`/`wm size` dengan reset.
  Kunci refresh vendor Transsion (`tran_*`) hanya ditulis di perangkat
  Transsion atau bila kuncinya memang sudah ada.
- **Tab Aplikasi**: daftar aplikasi pengguna + sistem (termasuk yang
  sudah tercopot untuk user ini), cari, filter, sortir ukuran APK,
  label "Umum dicopot" dari daftar bloatware terkurasi konservatif.
  Per aplikasi: ukuran APK (data/cache bila kamu memberi Akses
  penggunaan), bucket standby, whitelist Doze, batasi background,
  paksa berhenti, bekukan/cairkan, nonaktifkan/aktifkan, copot untuk
  user ini (aplikasi sistem, reversibel), pulihkan, compile
  speed-profile, dan profil Mode Game / Mode Tidur dengan snapshot
  keadaan asal. Daftar tercopot bisa dipulihkan massal sesudah
  pratinjau daftar dan konfirmasi.
- **Diagnosa baterai & Doze** baca-saja di Beranda: level, status,
  kesehatan, suhu, keadaan Doze, dan jumlah whitelist. Tidak mengubah
  apa pun dan tidak mengklaim hemat sekian persen.
- **Tab Rahasia**: pemindai kunci setting tersembunyi dan menu
  tersembunyi, dengan pagar rentang/tipe/denylist dan snapshot nilai
  asal yang ikut Pulihkan Semua.
- **Tab Terminal**: konsol shell Shizuku (uid 2000) dengan riwayat,
  perintah cepat, klasifikasi perintah destruktif, dan tombol Berhenti.
- **Log**: log perubahan + log eksekusi (perintah, exit, output dengan
  pola rahasia tersamar), ekspor ke berkas dengan pratinjau, dan log
  crash lokal.
- **Cadangan berkas**: ekspor snapshot + profil ke berkas JSON
  berversi dengan checksum lewat pemilih berkas sistem; impor
  memvalidasi ketat, menampilkan pratinjau, dan hanya memulihkan data
  — setting tidak langsung diterapkan.
- **Panduan Shizuku per merek** di tab Info (Infinix/Tecno/itel,
  Xiaomi, Samsung, Oppo/Realme/OnePlus, Vivo/iQOO, Pixel/AOSP).

Tanpa Shizuku aktif, aplikasi berjalan mode lihat saja: daftar dan
panduan tetap bisa ditelusuri, tombol pengubah dimatikan daripada
pura-pura jalan.

## Instalasi

Prasyarat:

- Android 8.0 ke atas (minSdk 26). Pairing Wireless Debugging butuh
  Android 11 ke atas; Android 8–10 hanya bisa start Shizuku lewat PC
  (ADB) atau root.
- Aplikasi **Shizuku** terpasang dan aktif. Sesudah HP restart, Shizuku
  tanpa root mati dan harus distart ulang — itu batas Shizuku.

Langkah:

1. Unduh APK Opt Mobileku dari halaman
   [Releases](https://github.com/qioceky/optmobileku/releases) dan
   pasang. Memasang menimpa versi lama aman karena signer-nya sama.
2. Pasang Shizuku, aktifkan Opsi Pengembang, nyalakan Debugging
   nirkabel, lalu pairing dan Start Shizuku (langkah rinci per merek
   ada di tab Info aplikasi).
3. Buka Opt Mobileku, ketuk **Minta Izin Shizuku**, setujui dialognya.
4. Bila Shizuku sering mati sendiri, setel baterai Shizuku ke "Tanpa
   batasan" dan kunci Shizuku di layar aplikasi terakhir.

## Pengaman: snapshot & Pulihkan Semua

Sebelum setting pertama kali diubah, nilai asalnya dicatat ke snapshot
lokal. Gagal membaca nilai asal membatalkan perubahan (fail-closed),
bukan dicatat sebagai "tidak ada". Snapshot ditulis atomik dengan
berkas cadangan; berkas korup dikarantina dan perubahan baru diblokir
sampai kamu memilih jalan keluarnya dengan sadar. Setiap penulisan
dibaca-balik: bila HP mengabaikan sebuah setting, aplikasi bilang
terus terang, bukan mengklaim berhasil.

**Pulihkan Semua** mengembalikan setting yang punya snapshot (animasi,
baterai, DNS Pribadi, scan WiFi, font, refresh, kunci tersembunyi,
penghemat data, `wm density`/`size`) ke nilai asal, dengan hasil per
butir. Di luar cakupannya: profil per aplikasi (lepas lewat tab
Aplikasi), pangkas cache dan optimasi ART/compile (tidak bisa
dibatalkan), serta aplikasi yang dinonaktifkan/dicopot (pulihkan lewat
tab Aplikasi). Data lokal tidak ikut backup Android — ekspor cadangan
berkas dari tab Info sebelum ganti HP atau mencopot aplikasi. Berkas
cadangan berisi daftar aplikasi berprofil dan nilai asal setting;
simpan seperti data pribadi.

Aplikasi inti sistem dan peran kritis aktif (launcher, keyboard,
dialer, SMS/browser bawaan, WebView, aksesibilitas, admin perangkat,
VPN always-on, Shizuku, Opt Mobileku sendiri) dilindungi di lapisan
inti: aksi membatasi/menghapus ditolak, bukan hanya disembunyikan.
Semua aksi hanya menyasar profil utama (user 0); profil kerja, Private
Space, Secure Folder, ruang kedua, dan aplikasi kloning di luar
sasaran.

## Izin

- Izin API Shizuku (`rikka.shizuku.manager.permission.API_V23`).
- `QUERY_ALL_PACKAGES` — inti tab Aplikasi dan pemindai menu
  tersembunyi; dinyatakan terbuka di sini dan di tab Info.
- **Tanpa izin INTERNET**, tanpa iklan, tanpa analytics. Daftar
  aplikasi, snapshot, dan log tidak dikirim ke mana pun.
- Ukuran data/cache per aplikasi hanya terbaca bila kamu sendiri
  memberi "Akses penggunaan" ke Opt Mobileku di Pengaturan Android.
  Aplikasi ini tidak mendeklarasikan izin statistik penggunaan dan
  tidak memintanya diam-diam; tanpa akses itu angkanya ditampilkan
  "tidak diketahui".

## Batas jujur

Shizuku adalah hak shell, **bukan root**: tidak ada governor CPU/GPU,
kernel, build.prop, atau klaim "FPS unlock". Tidak ada "RAM booster"
yang menutup aplikasi berulang-ulang — itu justru membuat HP lebih
lambat. Tidak ada otomatisasi terjadwal yang berjalan tanpa
sepengetahuanmu, dan tidak ada copot bloatware massal sekali ketuk:
label "Umum dicopot" hanya petunjuk, copot tetap per aplikasi dengan
konfirmasi.

## Build

Build rilis lewat GitHub Actions (`.github/workflows/build.yml`):
keystore tetap dipulihkan dari secret repo, APK release dibangun lalu
diverifikasi dengan `apksigner` resmi. Sidik jari penanda tangan harus
sama dengan keystore yang di-pin:

- Signer SHA-256: `A34A3196F98848AF36A5EC8A217E5E69189FADE495A21084C21AAEA84267764D`
- Package: `id.optmobileku`
- compileSdk/targetSdk 35, minSdk 26, Kotlin + Jetpack Compose.

Rancangan dan catatan keputusan ada di [`RANCANGAN.md`](RANCANGAN.md).

## Lisensi

[MIT](LICENSE) © 2026 xeyaro.
