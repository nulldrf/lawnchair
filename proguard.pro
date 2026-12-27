# The rules from AOSP are located in proguard.flags file, we can just maintain Lawnchair related rules here.

# Optimization options.
-allowaccessmodification
-dontusemixedcaseclassnames
-allowaccessmodification
-keepattributes InnerClasses, *Annotation*, Signature, SourceFile, LineNumberTable

# Remove some Kotlin overhead
-processkotlinnullchecks remove

# Common rules.
-keep class android.window.** { *; }
-keep class android.view.** { *; }

-keep,allowobfuscation class * implements android.window.OnBackInvokedCallback {
    public void onBackInvoked();
}
-keep,allowobfuscation class * implements android.window.OnBackAnimationCallback {
    public void onBackInvoked();
    public void onBackStarted(...);
    public void onBackProgressed(...);
    public void onBackCancelled();
}
-keepclassmembers,allowobfuscation class androidx.activity.OnBackPressedDispatcher$Api33Impl {
    *;
}
-keep,allowobfuscation class androidx.activity.OnBackPressedDispatcher$* { *; }

-keepclassmembers class * implements android.os.Parcelable {
  public static final ** CREATOR;
}

-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keepclassmembers class * implements java.io.Serializable {
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# Lawnchair specific rules.
-keep,allowshrinking,allowoptimization class app.lawnchair.LawnchairProto$* { *; }
-keep,allowshrinking,allowoptimization class app.lawnchair.LawnchairApp { *; }
-keep,allowshrinking,allowoptimization class app.lawnchair.LawnchairLauncher { *; }
-keep,allowshrinking,allowoptimization class app.lawnchair.compatlib.** { *; }
# Shizuku starts it by name in its own process.
-keep class app.lawnchair.blur.WallpaperCaptureService { <init>(); }

-keepclassmembers class app.lawnchair.compatlib.** implements android.app.ActivityOptions$OnAnimationStartedListener {
    public void onAnimationStarted(...);
}

-keepclassmembers class app.lawnchair.compatlib.** implements android.app.ActivityOptions$OnAnimationFinishedListener {
    public void onAnimationFinished(...);
}

# Keep Android 17 (API 37) 2-arg IOnBackInvokedCallback.onBackStarted overload
-keepclassmembers class * extends android.window.IOnBackInvokedCallback$Stub {
    public void onBackStarted(android.window.BackMotionEvent, boolean);
}

# Keep Android 17 (API 37) IDisplayWindowListener.onDisplayAnimationsDisabledChanged callback
-keepclassmembers class * extends android.view.IDisplayWindowListener$Stub {
    public void onDisplayAnimationsDisabledChanged(int, boolean);
}

-keep,allowshrinking,allowoptimization class com.google.protobuf.Timestamp { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

-keep class org.lsposed.hiddenapibypass.** { *; }

# HokoBlur
-keep class com.hoko.blur.** { *; }

# We intentionally remove it to replace Smartspacer's widget popup with our own Launcher3 popup
-dontwarn com.skydoves.balloon.*

# This shouldn't concern us much
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**
