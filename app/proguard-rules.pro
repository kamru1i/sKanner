# OpenCV JNI & Java bindings
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**

# Google ML Kit Text Recognition
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# Kotlinx Serialization / Navigation3 route keys
-keepattributes *Annotation*, InnerClasses, Signature
-keep,allowobfuscation,allowshrinking class kotlinx.serialization.** { *; }
-keep class me.kamrulislam.skanner.**$* { *; }
-keepclassmembers class me.kamrulislam.skanner.** {
    *** Companion;
}
-keepclasseswithmembers class me.kamrulislam.skanner.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities
-keep class me.kamrulislam.skanner.data.db.** { *; }

# Tesseract4Android / Leptonica JNI bindings
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-dontwarn com.googlecode.tesseract.android.**
-dontwarn com.googlecode.leptonica.android.**
