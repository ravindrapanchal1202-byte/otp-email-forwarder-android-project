# Optimization and obfuscation rules for OTP Email Forwarder
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep AndroidMail / Jakarta Mail & Activation providers loaded via reflection
-keep class javax.mail.** { *; }
-keep class com.sun.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.activation.** { *; }
-dontwarn javax.mail.**
-dontwarn com.sun.mail.**
-dontwarn javax.activation.**
-dontwarn java.awt.**
-dontwarn java.beans.**

# Keep BroadcastReceivers declared in AndroidManifest.xml
-keep public class * extends android.content.BroadcastReceiver
-dontwarn android.telephony.SmsManager
