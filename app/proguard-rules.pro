# R8 aktif sejak optimasi v1.0.0 (minify + shrink resources).
#
# ShellService adalah Shizuku user-service: proses shell memuatnya
# lewat refleksi dari nama class yang dikirim UserServiceArgs
# (ComponentName(package, ShellService::class.java.name)) dan
# memanggil konstruktor tanpa argumen. Nama class + konstruktor +
# metode binder TIDAK boleh diganti nama/dihapus R8.
-keep class id.optmobileku.shizuku.ShellService { *; }

# Kontrak binder manual: Stub/Proxy dan konstanta transaksi dipakai
# lintas proses (aplikasi <-> proses shell). DESCRIPTOR adalah
# string tetap, tapi nama class antarmuka dijaga utuh agar kedua
# sisi selalu sepakat.
-keep class id.optmobileku.shizuku.IShellService { *; }
-keep class id.optmobileku.shizuku.IShellService$* { *; }

# Pustaka Shizuku: ShizukuProvider (manifest), bindUserService, dan
# kelas AIDL internalnya dipanggil lintas proses/refleksi oleh
# Shizuku manager. Pustakanya kecil; menjaga utuh jauh lebih aman
# daripada menyusutkan beberapa KB dengan risiko bind gagal.
-keep class rikka.shizuku.** { *; }

# Komponen manifest (MainActivity, OptApplication, PresetTileService,
# FileProvider) dijaga otomatis oleh AAPT/R8 dari AndroidManifest.
# Tag user-service sudah eksplisit ("shell") di ShizukuCtl, jadi
# identitas service tidak bergantung nama class hasil obfuscation.
