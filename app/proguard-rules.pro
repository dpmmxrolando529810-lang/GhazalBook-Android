# GhazalBook v4.0.0 — True R8 Full Mode (aggressive inlining, devirtualization & dead-code stripping)
# Note: MainActivity is automatically kept by aapt2 manifest rules; TocItem/BookInfo use manual JSONObject (no reflection).
-dontwarn android.view.Window
-dontwarn android.view.View

# Strip any debug logging in release builds for zero runtime overhead
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
