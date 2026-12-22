# RANCANGAN — Opt Mobileku (settingan optimasi Android via Shizuku)

Tanggal: 2026-11-13. Status: **v1.1.1 RILIS 2026-12-22** (code 20) —
https://github.com/qioceky/optmobileku/releases/tag/v1.1.1
CI `50994342593` success, APK 7.981.938 byte SHA-256
`70dd31f7…99bf`, signer pin sama, tanpa INTERNET. Perbaikan bug
lapangan v1.1.0: navbar mengembang setinggi layar karena Row
fillMaxSize di dalam kontainer heightIn(min); kini tinggi tetap
68dp/84dp font besar. Sapuan pola sama: daftar/detail Aplikasi
weight(1f), tombol dialog bertumpuk tanpa fillMaxHeight, gradasi
baris chip dibatasi intrinsik. Logika Shizuku tidak diubah; R8
tetap mati. Menunggu uji lapangan Infinix HOT 60 Pro.
Sebelumnya **v1.1.0 RILIS 2026-12-22** (code 19) —
https://github.com/qioceky/optmobileku/releases/tag/v1.1.0
CI `50981958327` success, APK 7.982.306 byte SHA-256
`01fb64a8…13db`, signer pin sama, tanpa INTERNET. Upgrade
tampilan dari audit 15 jalur.
Sebelumnya **v1.0.4 RILIS 2026-12-22** (code 18) —
https://github.com/qioceky/optmobileku/releases/tag/v1.0.4
CI `50978550985` success, APK 7.951.390 byte SHA-256
`b4b06475…9495`, signer pin sama, tanpa INTERNET. Log lapangan
v1.0.3 membuktikan R8 bukan penyebab: satu percobaan bersih tanpa
R8 tetap timeout tanpa onServiceConnected — proses user-service
gagal start di Infinix X6885 Android 16/XOS user. Keputusan
v1.0.4: fallback proses langsung via IShizukuService.newProcess
(fasad Shizuku 13.1.5 tidak mengeksposnya; binder dari
Shizuku.getBinder()). Bind dicoba singkat 6 detik, lalu probe
`id` fallback; sukses = READY mode proses langsung (hero jujur),
diingat per sesi agar buka berikutnya langsung probe fallback.
Terminal/argv internal, timeout, cap output 256 KB, stdin EOF,
Berhenti, log, dan serialisasi sama seperti jalur user-service;
argv tetap tanpa shell. R8 tetap mati di rilis ini. Menunggu uji
lapangan: pasang menimpa v1.0.3, buka sekali, hero Shizuku ready
mode proses langsung.
Sebelumnya **v0.9.1 RILIS 2026-12-22** (code 13) —
https://github.com/qioceky/optmobileku/releases/tag/v0.9.1
CI `50942961434` success, APK 6.915.504 byte SHA-256
`a224069c…0586`, signer pin sama, tanpa INTERNET; belum teruji
lapangan. Tema tunggal
Kuning Dirapikan atas keputusan user sesudah v0.9.0: tema lain
dihapus beserta pemilihnya di Pengaturan (entri Pengaturan ikut
dihapus dari sheet Lainnya), pilihan tema lama dibersihkan saat
aplikasi dibuka, tampilan selalu kuning. Riwayat commit dan semua
release lama tetap. **v0.9.0 RILIS 2026-12-22** (code 12) —
https://github.com/qioceky/optmobileku/releases/tag/v0.9.0
CI `50937960626` success, APK 6.931.888 byte SHA-256
`e1cadff7…a6ec1`, signer pin sama, tanpa INTERNET; tampilan premium
navbar floating pill + ikon vektor. README dipangkas ringkas
(±70 baris, banner + pratinjau kuning berlabel mockup), detail pindah
ke `docs/panduan.md` + `docs/faq.md`. **v0.8.0 RILIS 2026-12-22** —
https://github.com/qioceky/optmobileku/releases/tag/v0.8.0
Paket A (fondasi snapshot fail-closed/atomik), B (keamanan aksi),
C (UI/platform), dan D (fitur baru + keterlihatan repo) terimplementasi
dan terbit sebagai v0.8.0 code 11: snapshot atomik + `.bak` +
karantina korup, Pulihkan jujur per butir dengan cakupan eksplisit,
perintah internal argv + validasi, cap output, binder rebind,
serialisasi aksi; aplikasi tercopot tetap tampil + filter Tercopot,
daftar lindung + tier risiko di lapisan inti, Terminal dengan
klasifikator perintah + tombol Berhenti, pagar tab Rahasia, redaksi
log; insets/IME, kontras, tab 4+Lainnya, gerbang `tran_*`, cakupan
user 0 dinyatakan, panduan Shizuku per merek; ekspor/impor cadangan
snapshot+profil ke berkas (envelope berversi + checksum, validasi
ketat, pratinjau, impor hanya memulihkan data), ukuran aplikasi +
sortir (data/cache hanya dengan Akses penggunaan yang diberikan
user, tanpa izin statistik baru), compile speed-profile per
aplikasi, diagnosa baterai/Doze baca-saja, pulihkan massal
tercopot, label bloatware terkurasi konservatif "Umum dicopot"
(tanpa copot massal), README dirapikan + README.en.md, lisensi MIT,
topics repo terpasang. targetSdk tetap 35. CI `50933496864`
success, APK 6.849.968 byte, SHA-256
`aa95cb58458a219a1d4221cee72660c36a32fe3b6c3a34f695e670fff698dbd2`,
signer sama `A34A3196…764D` (menimpa v0.7.0), tanpa izin INTERNET.
Menunggu uji lapangan user di Infinix HOT 60 Pro. **v0.7.0 RILIS 2026-11-14** atas
permintaan user ("tambahkan fitur terminal") — tab Terminal: konsol
shell Shizuku (sesi `TermSession` di luar komposisi agar tak hilang
saat ganti tab), riwayat persisten 50 (term_history.txt) ▲/▼, 8
perintah cepat, konfirmasi pola destruktif, output cap tampilan
20.000 char, non-interaktif (potong 120 dtk di service). CI
`43531690654` HIJAU sekali jalan, APK 6.686.116 byte, SHA-256
`a473f345…a992c`, signer SAMA (menimpa v0.6.0), izin tidak berubah.
Menunggu uji lapangan terminal user. **v0.6.0 RILIS 2026-11-14** atas
permintaan user ("cari fitur tersembunyi", keduanya dipilih) — tab
Rahasia: `HiddenScanner` pindai kunci system/secure/global berpola
menarik (ubah aman: snapshot generik `hidden:<ns>:<key>` + baca-balik;
`restoreAll` diperluas memulihkan entri hidden:) + menu tersembunyi
(kode rahasia SECRET_CODE 4636/8255/7594 via broadcast shell +
aktivitas exported berpola rahasia via PackageManager GET_ACTIVITIES).
CI `43528871439` HIJAU sekali jalan, APK 6.669.728 byte, SHA-256
`b26e8540…4213`, signer SAMA (menimpa v0.5.0), izin tidak berubah.
Menunggu uji lapangan tab Rahasia user. **v0.5.0 RILIS 2026-11-14** atas pilihan
user ("Ekspor log dan 2,3") — Ekspor Log ke file (Simpan SAF + Bagikan
FileProvider, header info HP), ringkasan hitungan ✓/GAGAL di tab Log,
Tile Quick Settings pemutar preset (PresetTileService; jujur: butuh
Shizuku jalan, bila belum siap membuka aplikasi). CI `43526742021`
HIJAU sekali jalan, APK 6.636.956 byte, SHA-256 `398826c8…15ce6`,
signer SAMA (menimpa v0.4.0), izin tidak berubah. Menunggu uji lapangan
ekspor & tile user. **v0.4.0 RILIS 2026-11-14** atas perintah
user ("Lanjutkan") — profil per aplikasi: Mode Game (bucket active +
whitelist Doze + bg allow) / Mode Tidur (restricted + cabut whitelist +
bg ignore), snapshot trio otomatis + Lepas Profil memulihkan keadaan
asal, penanda hanya bila 3/3 baca-balik sukses, Terapkan Ulang Semua
Profil, ekspor snapshot JSON di Info, teks plafon refresh XOS
terverifikasi; CI run `43525127947` hijau setelah 1x fix urutan
deklarasi fungsi lokal, APK 6.636.168 byte, SHA-256 `45f19317…58da6`,
signer SAMA (menimpa v0.3.3). Menunggu uji lapangan profil user.
**v0.3.3 RILIS 2026-11-14** (diagnosis
refresh tanpa cap; bukti dumpsys: gerbang 90Hz di pemilihan mode vendor).
**v0.3.2 RILIS 2026-11-14** (Log Eksekusi
rinci: perintah + exit + output, atas permintaan user; CI hijau, signer sama).
**v0.3.1 RILIS 2026-11-14** (fix refresh
rate jalur Transsion `tran_*` setelah uji lapangan v0.3.0 di Infinix
ditolak & lock 60Hz; CI hijau, signer sama).
**v0.3.0 RILIS 2026-11-13** atas perintah
user ("Lanjutkan" kedua — v0.3 tampilan & jaringan; CI hijau, signer sama).
**v0.2.0 RILIS 2026-11-13** atas perintah
user ("Lanjutkan") — CI run `43450776481` hijau setelah 1x perbaikan
kompilasi (Elvis di setEnabled), APK 6.587.016 byte, SHA-256 APK
`308020a4…6fdf`, signer SAMA dengan v0.1.0 (menimpa, tanpa uninstall),
izin kini +QUERY_ALL_PACKAGES. Menunggu uji lapangan tab Aplikasi.
**v0.1.0 RILIS 2026-11-13** (repo PUBLIK
`qioceky/optmobileku`, CI run `43448045885` HIJAU sekali jalan, APK
6.537.828 byte, SHA-256 APK `8eb72bd1…1f9c`, signer SHA-256
`A34A3196…764D` terverifikasi apksigner resmi di CI dan lokal, kelas
manifest semua ada di DEX). Menunggu uji lapangan user.
Keputusan user (2026-11-13 21:54 WIB): **lengkap bertahap, mulai dari
v0.1 preset** — roadmap v0.1 → v0.4 di bawah dikunci.
Catatan v0.1: izin `QUERY_ALL_PACKAGES` DITUNDA ke v0.2 (belum dibutuhkan
preset/optimasi dasar; v0.1 hanya izin API Shizuku, tanpa INTERNET).
Permintaan user (2026-11-13 21:49 WIB): "Buatkan project baru aplikasi,
settingan optimasi android via shizuku — Nama app: Opt Mobileku"

## Identitas

- Nama: **Opt Mobileku**
- Package: `id.optmobileku`
- Repo: PUBLIK `qioceky/optmobileku`
- Lisensi: MIT © 2026 xeyaro (sejak persiapan v0.8.0)
- Lokal: `~/workspace/optmobileku/`
- Bahasa UI: Indonesia
- Gaya visual: soft neobrutalism (kertas #FFFDF7, tinta #161616, kuning
  #FFD02E, hijau #2FBF71, merah #FF5A5A, biru #DCEEFF) — sama dengan
  MikroKu & RuangKlon. Mockup menyertai rancangan ini.
- Tanpa iklan, tanpa analytics, tanpa backend, **tanpa INTERNET** (target).
  Semua perubahan hanya di HP user sendiri.
- HP acuan: Infinix HOT 60 Pro user (sama seperti project sebelumnya).

## Apa itu Shizuku di aplikasi ini (keputusan teknis inti)

Shizuku menjalankan service dengan hak **shell (uid 2000 / level ADB)**,
BUKAN root. Opt Mobileku menjalankan perintah shell lewat Shizuku
UserService (pola RuangApung yang sudah terbukti jalan di HP user):

- Library: Shizuku API **13.1.5** — `dev.rikka.shizuku:api` +
  `dev.rikka.shizuku:provider` sebagai artifact TERPISAH.
  (Pelajaran RuangApung v0.2.0: provider pindah artifact di v13;
  mendeklarasikan class provider lama = crash saat buka. Verifikasi isi
  AAR sebelum menulis manifest, jangan menebak.)
- Perintah dijalankan serial lewat satu UserService, dengan timeout
  eksplisit, dan **setiap penulisan WAJIB dibaca-balik (read-back)**:
  `settings get …` setelah `settings put …`. Android 14+ makin banyak
  kunci yang diam-diam diabaikan OEM — read-back adalah satu-satunya
  bukti tweak benar-benar diterapkan. UI menampilkan status per tweak:
  DITERAPKAN ✓ / DITOLAK HP ✕ / BELUM DICOBA.
- Mode tanpa Shizuku: aplikasi tetap buka sebagai **mode lihat saja** —
  diagnosis perangkat + nilai setting saat ini (yang bisa dibaca publik)
  + panduan mengaktifkan Shizuku (wireless debugging). Tidak ada tombol
  optimasi yang pura-pura jalan tanpa Shizuku.

## Katalog tweak — semua diverifikasi dari dokumentasi/sumber shell Android

### 1. Kelancaran UI (settings global)
- `window_animation_scale`, `transition_animation_scale`,
  `animator_duration_scale` — pilihan 1.0 (normal) / 0.5 (cepat) / 0 (mati).
  Ini tweak rasa-cepat paling nyata dan paling aman; revert = tulis 1.0.

### 2. Kompilasi aplikasi / ART (cmd package)
- `cmd package bg-dexopt-job` — optimasi semua aplikasi pakai profil
  (job yang sama dengan "App Booster" bawaan OEM). Sekali jalan, bukan
  loop; HP bisa hangat & sibuk beberapa menit — UI wajib memperingatkan.
- `cmd package compile -m speed-profile -f <pkg>` per aplikasi terpilih.
- `pm trim-caches <size>` — pangkas cache semua aplikasi sampai target
  bebas tertentu (mis. `999999999999` = pangkas semaksimalnya yang aman).

### 3. Baterai
- Penghemat baterai: `cmd power set-mode 1|0` (lebih resmi daripada
  menulis `low_power` mentah).
- Baterai adaptif: `settings put global adaptive_battery_management_enabled 1|0`.
- **Daftar putih Doze per aplikasi**: `dumpsys deviceidle whitelist +<pkg>` /
  `-<pkg>` — tambah/kurangi aplikasi yang boleh jalan bebas di background.
- **Bucket standby per aplikasi**: `am set-standby-bucket <pkg>
  active|working_set|frequent|rare|restricted` (+ `am get-standby-bucket`).
- **AppOps background**: `cmd appops set <pkg> RUN_ANY_IN_BACKGROUND
  allow|ignore`, `RUN_IN_BACKGROUND allow|ignore`, `WAKE_LOCK allow|ignore`
  (yang terakhir ditandai AGRESIF — bisa menunda notifikasi aplikasi itu).

### 4. Aplikasi & bloatware
- Daftar semua aplikasi (user + sistem) via PackageManager.
- Nonaktifkan / aktifkan: `pm disable-user --user 0 <pkg>` / `pm enable <pkg>`.
- Bekukan sementara: `pm suspend --user 0 <pkg>` / `pm unsuspend`.
- Copot untuk user ini saja: `pm uninstall -k --user 0 <pkg>` —
  **reversibel** dengan `cmd package install-existing <pkg>`; tombol
  "Pulihkan" wajib ada di layar yang sama. Data aplikasi TIDAK ikut
  musnah di partisi sistem, tapi data user aplikasi itu hilang — peringatan
  eksplisit sebelum eksekusi.
- Paksa berhenti: `am force-stop <pkg>`. Hapus cache per aplikasi:
  lewat `pm clear --cache-only` bila didukung build, bila tidak tombol
  ini disembunyikan (jangan pakai `pm clear` penuh = hapus data).
- **Daftar lindung (tidak bisa dinonaktifkan/dicopot dari aplikasi ini):**
  SystemUI, Settings, launcher aktif, keyboard aktif, Telepon, Shizuku,
  Opt Mobileku sendiri, Google Play Services, dan package inti OEM yang
  masuk daftar blokir terkurasi. Daftar ini hardcoded + tampil transparan.

### 5. Jaringan & data
- DNS Pribadi: `settings put global private_dns_mode off|opportunistic|hostname`
  + `private_dns_specifier` (mis. `dns.google`, `one.one.one.one`).
- Penghemat data global: `cmd netpolicy set restrict-background true|false`.
- Pemindaian WiFi selalu-aktif: `settings put global wifi_scan_always_enabled 0|1`.

### 6. Tampilan
- Skala font: `settings put system font_scale 0.85|1.0|1.15|1.3`.
- Refresh rate (EKSPERIMENTAL, per-OEM): `settings put system
  peak_refresh_rate` + `min_refresh_rate` — WAJIB read-back; bila HP
  menolak / mengabaikan, UI bilang terus terang "tidak didukung HP ini",
  bukan mengklaim berhasil. Infinix user belum terverifikasi untuk kunci ini.
- Kepadatan/resolusi layar (`wm density`, `wm size`) **DITUNDA ke v0.3**
  dan hanya dengan tombol Reset bawaan (`wm density reset`, `wm size reset`)
  di layar yang sama — risiko salah nilai = tampilan kacau.

## Yang TIDAK bisa & TIDAK akan diklaim (batas jujur)

- **Bukan root**: tidak bisa ganti CPU/GPU governor, kernel, thermal,
  build.prop persisten, atau voltage. Aplikasi "game booster" yang
  mengklaim itu tanpa root pada dasarnya berbohong — Opt Mobileku tidak.
- Tidak ada "RAM booster" loop yang menutup aplikasi berulang-ulang —
  itu justru bikin HP lebih lambat & boros (aplikasi cold-start lagi).
- Tidak ada tweak `setprop` sulap / kode "FPS unlock" dari internet yang
  tidak terverifikasi. Setiap tweak di katalog punya perintah, nilai
  asal, dan cara revert yang tercatat.
- Sebagian kunci settings berbeda antar OEM (XOS Infinix vs AOSP);
  yang gagal read-back ditampilkan sebagai gagal, bukan disembunyikan.

## Pengaman (wajib sejak v0.1, bukan menyusul)

1. **Snapshot & Pulihkan**: sebelum perubahan PERTAMA, aplikasi menyimpan
   nilai asal semua kunci settings yang akan disentuh + daftar perubahan
   per aplikasi. Satu tombol **"Pulihkan Semua"** mengembalikan ke
   keadaan sebelum Opt Mobileku menyentuh apa pun.
2. **Log perubahan lokal**: setiap aksi tercatat (waktu, perintah ringkas,
   nilai sebelum → sesudah, hasil read-back). Bisa diekspor/disalin user.
3. **Konfirmasi dua langkah** untuk aksi destruktif: copot user-0,
   nonaktifkan aplikasi sistem, bucket `restricted`, AppOps WAKE_LOCK ignore.
4. **Read-back verification** untuk semua penulisan settings (lihat atas).
5. Penangkap crash lokal (pola RuangApung/MikroKu: log bisa disalin user).

## Arsitektur

- Kotlin native + Jetpack Compose, lapis sederhana:
  UI (Compose) → ViewModel → `OptimizerRepository` → `ShizukuShell`
  (UserService Shizuku, Runtime.exec sebagai uid 2000) + `SettingsStore`
  (DataStore: snapshot, log, preset aktif) .
- Izin Android target: `QUERY_ALL_PACKAGES` (inti aplikasi ini memang
  mengelola aplikasi lain — dicantumkan jujur di README & Play-style
  disclosure di dalam aplikasi) + izin runtime Shizuku itu sendiri.
  Tanpa INTERNET. Tanpa izin berbahaya lain.
- Toolchain disamakan project lain: Gradle 8.14.5, AGP 8.13.2, JDK 21,
  compileSdk/targetSdk 35, minSdk 26.
- Build **hanya** via GitHub Actions CI (Gradle tidak bisa jalan di VM
  Muse). Keystore JKS di-pin sejak rilis pertama (secret repo terpisah
  per aplikasi, pola skill android_ci_apk_signing), verifikasi rilis
  pakai `apksigner` resmi + cek semua class komponen manifest ada di DEX.

## Preset 1-tap (inti v0.1)

| Preset | Animasi | Baterai | Lainnya |
|---|---|---|---|
| **Hemat Baterai** | 0.5x | Penghemat ON, adaptif ON, trim cache | Bucket aplikasi jarang-pakai → `rare` (daftar dipilih user) |
| **Seimbang** (bawaan) | 0.5x | Penghemat OFF, adaptif ON | bg-dexopt dijadwalkan manual dari tombol |
| **Performa / Game** | 0 (mati) | Penghemat OFF, adaptif OFF, game masuk whitelist Doze | Compile `speed-profile` untuk game terpilih |
| **Pulihkan** | kembali ke snapshot | kembali ke snapshot | semua per-app dibatalkan |

Preset BUKAN sulap terpisah — isinya persis tweak katalog di atas,
diterapkan berurutan, dan hasilnya per item tampil di log. User bisa
ubah manual setelah preset diterapkan (status preset jadi "Kustom").

## Roadmap bertahap (usulan — menunggu pilihan user)

### v0.1 — Fondasi + preset (rilis pertama)
- Onboarding Shizuku 5-status (pola RuangApung: belum terpasang /
  belum jalan / belum izin / siap / ditolak) + mode lihat-saja.
- Beranda: info perangkat (model, Android, RAM, penyimpanan, baterai),
  status Shizuku, preset aktif, tombol Pulihkan Semua.
- Preset 1-tap: Hemat / Seimbang / Performa + snapshot & log perubahan.
- Optimasi manual: skala animasi (0 / 0.5 / 1), penghemat baterai,
  baterai adaptif, bg-dexopt, trim cache — semua dengan read-back.
- Tolok ukur go/no-go: di Infinix user, animasi berubah nyata, preset
  Hemat menyalakan penghemat baterai, dan Pulihkan mengembalikan
  semua nilai ke asal (terverifikasi read-back).

### v0.2 — Manajemen aplikasi
- Daftar aplikasi user + sistem, cari, urut ukuran.
- Per aplikasi: bucket standby, whitelist Doze, AppOps background,
  force-stop, suspend, disable (dengan daftar lindung), copot user-0
  + pulihkan (install-existing).

### v0.3 — Tampilan & jaringan
- DNS Pribadi, penghemat data, scan WiFi, skala font.
- Refresh rate eksperimental (read-back, jujur bila ditolak HP).
- wm density/size dengan tombol reset di tempat.

### v0.4 — Profil per aplikasi & pendalaman
- Profil "Mode Game": kumpulan aplikasi + preset yang diterapkan
  sekaligus; profil "Mode Tidur" (hemat maksimal).
- Riwayat/grafik log perubahan, ekspor snapshot.
- (Kandidat, belum dipesan) widget / tile Quick Settings untuk ganti preset.

## Yang TIDAK masuk (sengaja)
- Root-only tweaks, Xposed/LSPosed hooks, overlay "FPS meter" palsu.
- Menonaktifkan aplikasi inti di luar daftar lindung.
- Otomatisasi berkala yang berjalan tanpa sepengetahuan user
  (tidak ada background service pemantau di v0.1–v0.3).
