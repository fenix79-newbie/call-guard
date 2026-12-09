# Manifest components, workers, and receivers are created by name.
-keep class com.callguard.CallGuardApp { *; }
-keep class com.callguard.screening.CallGuardScreeningService { *; }
-keep class com.callguard.ui.MainActivity { *; }
-keep class com.callguard.ui.PostCallPromptActivity { *; }
-keep class com.callguard.call.PostCallActionReceiver { *; }
-keep class com.callguard.work.BootReceiver { *; }
-keep class com.callguard.work.GithubSyncWorker { *; }
-keep class com.callguard.work.SubscriptionSyncWorker { *; }
-keep class com.callguard.work.FeedbackSyncWorker { *; }
-keep class com.callguard.ui.InstallResultReceiver { *; }

-keep class * extends androidx.work.ListenableWorker { *; }
-keepclassmembers class * extends androidx.work.ListenableWorker { <init>(android.content.Context,androidx.work.WorkerParameters); }

# FileProvider and the package installer read these at runtime.
-keep class androidx.core.content.FileProvider { *; }

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn org.bouncycastle.**
-dontwarn com.google.crypto.tink.**
-dontwarn kotlinx.serialization.**
-keep class kotlinx.serialization.** { *; }
-keep class com.google.crypto.tink.** { *; }
-keep class androidx.security.crypto.** { *; }

-keep class kotlin.coroutines.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

-keep class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**
