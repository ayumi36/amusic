# Keep real class and method names so crash traces stay readable.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*

# NewPipeExtractor and the Rhino JS engine it runs use reflection.
-keep class org.schabi.newpipe.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.**

# protobuf-lite reads fields by reflection (NewPipe and Firestore).
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }

# Credential Manager loads the Play services provider by reflection.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# Optional JDK classes referenced by libraries but absent on Android.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn javax.annotation.**
-dontwarn jdk.dynalink.**
-dontwarn com.google.re2j.**
-dontwarn com.google.errorprone.**
