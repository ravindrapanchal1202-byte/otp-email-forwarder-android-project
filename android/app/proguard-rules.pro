# Optimization and obfuscation rules for SMS Forwarder
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep BroadcastReceivers declared in AndroidManifest.xml
-keep public class * extends android.content.BroadcastReceiver
-dontwarn android.telephony.SmsManager
