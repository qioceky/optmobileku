# R8 aktif sejak optimasi v1.0.0 (minify + shrink resources).
#
# PELAJARAN v1.0.0 (bug lapangan Infinix/Android 16): izin Shizuku
# diberikan tapi user-service tidak pernah READY. Bedah DEX APK
# rilis membuktikan keep lama hanya mencakup rikka.shizuku.**,
# sedangkan kelas AIDL server moe.shizuku.server.** terobfuscate
# menjadi a..l dan antarmuka IShizukuService dikosongkan R8.
# Seluruh permukaan Shizuku yang menyeberang proses WAJIB utuh:
# rikka.shizuku (API+provider), moe.shizuku (AIDL server +
# BinderContainer Parcelable yang CREATOR-nya dibaca refleksi),
# dan paket shizuku aplikasi ini sendiri.
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class id.optmobileku.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# ShellService adalah Shizuku user-service: proses shell memuatnya
# lewat refleksi dari nama class yang dikirim UserServiceArgs dan
# memanggil konstruktor (Context) atau tanpa argumen. Nama class +
# kedua konstruktor + metode binder tidak boleh diganti/dihapus;
# aturan paket di atas sudah mencakupnya, baris ini penegas.
-keep class id.optmobileku.shizuku.ShellService {
    public <init>();
    public <init>(android.content.Context);
    public <methods>;
}

# Komponen manifest (MainActivity, OptApplication, PresetTileService,
# FileProvider) dijaga otomatis oleh AAPT/R8 dari AndroidManifest.
# Tag user-service sudah eksplisit ("shell") di ShizukuCtl, jadi
# identitas service tidak bergantung nama class hasil obfuscation.
