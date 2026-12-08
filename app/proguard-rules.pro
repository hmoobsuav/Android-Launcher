# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep launcher activity
-keep public class com.java.myapplication.ShoreActivity {
    public <methods>;
}

# Keep Entry class for reflection
-keep class com.java.myapplication.ShoreActivity$Entry {
    <fields>;
    <methods>;
}

# Keep Dock component
-keep class com.java.myapplication.ShoreDock {
    public <methods>;
}

# Keep custom views with their constructors for inflation
-keepclassmembers public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Remove logging in release builds
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}

# Optimization settings
-optimizationpasses 5
-dontpreverify
-allowaccessmodification
-optimizations !code/simplification/arithmetic,!field/*,!class/merging/*

# Keep line numbers for stack traces (optional, can remove for smaller APK)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile