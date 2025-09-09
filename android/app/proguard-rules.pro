# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebRTC, you may want to tell ProGuard not to warn
-dontwarn org.webrtc.**

# Keep native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep WebSocket related classes
-keep class org.java_websocket.** { *; }

# Keep MediaCodec related classes for video encoding
-keep class android.media.** { *; }

# Keep Camera2 related classes
-keep class android.hardware.camera2.** { *; }
