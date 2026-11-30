# Call screening and workers are referenced from the manifest.
-keep class com.callguard.screening.CallGuardScreeningService { *; }
-keep class com.callguard.work.** { *; }
-keep class com.callguard.call.PostCallActionReceiver { *; }
