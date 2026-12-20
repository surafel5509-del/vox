# VoxMotion Studio ProGuard / R8 rules
-keepattributes *Annotation*
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keep class org.osmdroid.** { *; }
