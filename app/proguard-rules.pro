-keepattributes Signature
-keepattributes *Annotation*
-keep class com.aura.relay.** { *; }
-dontwarn com.google.zxing.**

# Room & WorkManager (prevents R8 Full Mode from stripping WorkDatabase_Impl.<init>())
-keep class * extends androidx.room.RoomDatabase { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>(...);
    <init>(...);
}
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(...);
}

# AndroidX App Startup
-keep class * extends androidx.startup.Initializer { *; }

# ZXing Barcode Scanner
-keep class com.journeyapps.barcodescanner.** { *; }
-keep class com.google.zxing.** { *; }
