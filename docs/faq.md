# FAQ Opt Mobileku

Ringkasan aplikasi ada di [README](../README.md); instalasi dan
pengaman rinci di [panduan](panduan.md).

## HP saya bisa rusak tidak?

Tidak ada jaminan mutlak untuk alat yang mengubah pengaturan sistem, tapi
pengamannya berlapis: nilai asal dicatat sebelum diubah, gagal membaca
nilai asal membatalkan perubahan, setiap penulisan terverifikasi,
aplikasi inti dan peran kritis aktif dilindungi di lapisan inti, dan
aksi destruktif butuh konfirmasi. Yang tetap tidak bisa dibatalkan:
pangkas cache, optimasi ART/compile, dan data aplikasi yang dicopot
dari profil utama. Mulai dari satu preset lalu Pulihkan Semua dulu
sebelum mengubah yang lain.

## Kenapa harus Shizuku?

Tanpa root, aplikasi biasa tidak boleh mengubah pengaturan sistem,
menonaktifkan aplikasi lain, atau menjalankan perintah shell. Shizuku
memberi hak shell (uid 2000, level ADB) lewat pairing debugging
nirkabel atau ADB, tanpa membuka bootloader dan tanpa root. Opt
Mobileku memakai hak itu; Shizuku sendiri tetap aplikasi terpisah
yang kamu aktifkan dan bisa kamu matikan kapan saja.

## Shizuku mati sesudah restart, kenapa?

Normal. Tanpa root, Shizuku berjalan sebagai proses yang dimulai lewat
debugging nirkabel/ADB, dan proses itu tidak bertahan melewati
restart. Aktifkan ulang dari aplikasi Shizuku; pengaturan yang sudah
diterapkan Opt Mobileku tidak ikut hilang, dan snapshot Pulihkan
tetap tersimpan lokal.

## Aplikasi yang saya copot bisa kembali?

Aplikasi sistem yang dicopot dari profil utama bisa dipulihkan dari tab
Aplikasi (termasuk pulihkan massal sesudah pratinjau dan konfirmasi),
karena berkasnya masih ada di partisi sistem. Data aplikasi itu
dipertahankan saat dicopot dan ikut kembali dipakai sesudah dipulihkan,
selama belum dibersihkan lewat Pengaturan Android. Aplikasi pengguna yang dicopot tidak bisa
dipulihkan dengan cara yang sama, pasang ulang dari sumber asalnya.
Label "Umum dicopot" hanya petunjuk dari daftar bloatware terkurasi
konservatif; copot tetap per aplikasi dengan konfirmasi, tidak ada
copot massal sekali ketuk.

## Ini root? Bisa unlock FPS / ganti governor?

Bukan root, dan tidak bisa. Hak shell tidak menjangkau governor
CPU/GPU, kernel, thermal, atau build.prop persisten. Aplikasi "game
booster" yang mengklaim itu tanpa root pada dasarnya berbohong. Opt
Mobileku juga tidak punya "RAM booster" yang menutup aplikasi
berulang-ulang; itu justru membuat HP lebih lambat. Refresh rate
bersifat eksperimental per merek: kunci vendor Transsion (`tran_*`)
hanya ditulis di perangkat Transsion atau bila kuncinya memang sudah
ada, dan bila HP mengabaikan pengaturannya aplikasi bilang terus terang
lewat baca-balik, bukan mengklaim berhasil.

## Kenapa tidak ada di Play Store?

Alat seperti ini butuh `QUERY_ALL_PACKAGES` untuk mendaftar dan
mengelola aplikasi lain, dan sifatnya memang alat sistem. Distribusi
lewat rilis GitHub membuat signer dan isi APK bisa diverifikasi
sendiri; sidik jari signer tercatat di [panduan](panduan.md#build).

## Data saya dikirim ke mana?

Ke mana-mana tidak. Aplikasi tidak punya izin INTERNET, tanpa iklan,
tanpa analytics. Daftar aplikasi, snapshot, profil, dan log tinggal
lokal di HP. Ekspor cadangan dan log hanya terjadi bila kamu sendiri
memilih berkas tujuan atau membagikannya, dan log diekspor dengan
pratinjau serta pola rahasia tersamar.

## Merek HP saya didukung?

Android 8.0 ke atas, semua aksi menyasar profil utama (user 0) saja:
profil kerja, Private Space, Secure Folder, ruang kedua, dan aplikasi
kloning di luar sasaran. Panduan aktivasi Shizuku per merek ada di tab
Info. Sebagian kunci pengaturan berbeda antar merek; yang gagal
baca-balik ditampilkan sebagai gagal, bukan disembunyikan. Perangkat
acuan pengembangan adalah Infinix HOT 60 Pro; merek lain belum tentu
teruji lapangan, jadi laporkan hasilmu lewat issue.

## Bagaimana melaporkan bug?

Ekspor log dari tab Log (sudah teredaksi, ada pratinjau sebelum
dibagikan), lalu buka issue di repo ini dengan model HP, versi
Android, versi Opt Mobileku, dan langkah yang memicu masalah. Jangan
tempel berkas cadangan snapshot ke issue publik; isinya daftar
aplikasi dan nilai pengaturanmu.
