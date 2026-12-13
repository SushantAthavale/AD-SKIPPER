# Gson uses reflection and generic type tokens.
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keep public class * implements java.lang.reflect.Type
-keep class com.example.ytskipper.AdLearner$LearnData { *; }
-keep class com.example.ytskipper.AdLearner$LearnApp { *; }
-keep class com.example.ytskipper.Prefs$TrainEvent { *; }
-dontwarn com.google.gson.**
