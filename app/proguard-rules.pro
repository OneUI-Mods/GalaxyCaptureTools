# ==============================================================================
# GalaxyCaptureTools R8 Full Mode 最適化ルール
# ==============================================================================

# 積極的なインライン化・アクセス最適化・内部パッケージ集約を有効化
-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'o'

# Vector (libxposed API 102) のエントリーポイントとライフサイクルメソッドを保持
-keep class net.ryuya_dev.galaxycapture.HookEntry {
    public <init>();
    public void onModuleLoaded(io.github.libxposed.api.XposedModuleInterface$ModuleLoadedParam);
    public void onPackageReady(io.github.libxposed.api.XposedModuleInterface$PackageReadyParam);
    public void onSystemServerStarting(io.github.libxposed.api.XposedModuleInterface$SystemServerStartingParam);
    public boolean onHotReloading(io.github.libxposed.api.XposedModuleInterface$HotReloadingParam);
    public void onHotReloaded(io.github.libxposed.api.XposedModuleInterface$HotReloadedParam);
}

# AndroidManifest 登録コンポーネント
-keep class net.ryuya_dev.galaxycapture.CaptureApplication { *; }
-keep class net.ryuya_dev.galaxycapture.ConfigProvider { *; }
-keep class net.ryuya_dev.galaxycapture.BootReceiver { *; }
-keep class net.ryuya_dev.galaxycapture.compat.DexKitProvider { *; }

# libxposed service の Binder / AIDL / Parcelable 境界のみ保持
-keep class io.github.libxposed.service.XposedProvider { *; }
-keep class io.github.libxposed.service.XposedServiceHelper {
    static void onBinderReceived(android.os.IBinder);
}
-keep,allowoptimization interface io.github.libxposed.service.I* extends android.os.IInterface { public <methods>; }
-keep,allowoptimization class io.github.libxposed.service.I*$Stub extends android.os.Binder {
    public <init>();
    public static *** asInterface(android.os.IBinder);
    public android.os.IBinder asBinder();
    public boolean onTransact(int, android.os.Parcel, android.os.Parcel, int);
}
-keep,allowoptimization class io.github.libxposed.service.I*$Stub$Proxy implements android.os.IInterface {
    <init>(android.os.IBinder);
    public <methods>;
}
-keep class io.github.libxposed.service.* implements android.os.Parcelable {
    public static final ** CREATOR;
    public void writeToParcel(android.os.Parcel, int);
    public int describeContents();
}

# DexKit JNI (libdexkit.so) から直接参照される native メソッドのみ保持
-keepclasseswithmembers,includedescriptorclasses class org.luckypray.dexkit.** {
    native <methods>;
}

# ホストアプリ側 ClassLoader / DexKit へ文字列で渡すライブラリクラス名の R8 書き換えを防止
-keep class androidx.appcompat.app.AlertDialog
-keep class androidx.appcompat.widget.SwitchCompat

# compileOnly 依存に対する警告抑止
-dontwarn io.github.libxposed.**
-dontwarn org.luckypray.dexkit.**
