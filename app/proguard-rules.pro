# Keep ML Kit classes used via reflection
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**
-keep class com.google.android.libraries.vision.** { *; }
-dontwarn com.google.android.libraries.vision.**

# Keep our AccessibilityService
-keep public class com.local.shortdramahelper.AutoDramaService extends android.accessibilityservice.AccessibilityService
