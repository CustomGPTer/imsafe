-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class uk.jj.imsafe.**$$serializer { *; }
-keepclassmembers class uk.jj.imsafe.** {
    *** Companion;
}
-keepclasseswithmembers class uk.jj.imsafe.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
