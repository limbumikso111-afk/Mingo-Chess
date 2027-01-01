# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Firestore maps documents onto the OnlineModels.kt data classes by reflection (no-arg
# constructors, field names, @PropertyName). Previously the ENTIRE online package -
# 9 repositories, view models, Glicko-2 math, sync engine - was kept unshrunk/unrenamed;
# only the DTOs actually read/written by Firestore need keeping now.
-keepattributes Signature,*Annotation*
-keep class com.example.online.OnlineModelsKt { *; }
-keep class com.example.online.QuickChatPreset { *; }
-keep class com.example.online.ReportCategory { *; }
-keep class com.example.online.HostColorPreference { *; }
-keep class com.example.online.OnlineConnectionState { *; }
-keep class com.example.online.OnlineTimeControlPreset { *; }
-keep class com.example.online.PrivateAccount { *; }
-keep class com.example.online.PublicProfile { *; }
-keep class com.example.online.RatingHistoryEntry { *; }
-keep class com.example.online.MatchmakingEntry { *; }
-keep class com.example.online.PrivateInvite { *; }
-keep class com.example.online.OnlineMatch { *; }
-keep class com.example.online.OnlineMove { *; }
-keep class com.example.online.QuickChatMessage { *; }
-keep class com.example.online.CompletedGame { *; }
-keep class com.example.online.PlayerRecentGame { *; }
-keep class com.example.online.LiveGame { *; }
-keep class com.example.online.FriendEntry { *; }
-keep class com.example.online.BlockEntry { *; }
# Firestore CustomClassMapper reads enum constants through values()/valueOf().
-keepclassmembers enum com.example.online.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Credential Manager (Google Sign-In)
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# Smaller dex: move renamed classes into the root package; allow access
# modification so R8 can merge/inline more classes (Firestore DTOs above are
# -keep'd, so reflection on them is unaffected).
-repackageclasses ''

# Strip debug/verbose/info Log calls from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
