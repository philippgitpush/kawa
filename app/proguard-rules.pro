# Keep class and method names for app code and common networking/coroutine classes so
# stack traces in opt-in error reports stay readable. -keepnames only prevents renaming;
# unused code is still removed and the rest of the codebase stays optimized.
-keepnames class com.philippgitpush.kawa.** { *; }
-keepnames class okhttp3.** { *; }
-keepnames class okio.** { *; }
-keepnames class kotlinx.coroutines.** { *; }
