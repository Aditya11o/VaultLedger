# VaultLedger Release R8 / ProGuard Rules
#
# Most dependencies (Firebase Auth/Firestore/Storage/AppCheck/AI, WorkManager,
# CredentialManager, ML Kit OCR, Biometric, DataStore, Coil, Lottie, Compose)
# ship their own consumer ProGuard rules merged automatically by AGP.
# Only minimal, evidence-based project rules are declared here.

# Preserve line numbers for de-obfuscated stack traces via R8 mapping.txt
# while stripping original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager reflectively instantiates CoroutineWorker subclasses by (Context, WorkerParameters).
-keep class com.example.notifications.SplitReminderWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Android framework instantiates manifest-declared AppWidgetProvider by class name.
-keep class com.example.widget.VaultSummaryWidgetProvider {
    public <init>();
}

# Preserve runtime annotation metadata used by Android/Firebase/Compose libraries.
-keepattributes *Annotation*

# Room 2.6.1 consumer rules omit <init>() under R8 Full Mode (AGP 9.1.1).
# Preserve the reflective no-arg constructor required by WorkManager's WorkDatabase_Impl.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
