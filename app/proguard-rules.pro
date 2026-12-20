# Keep manifest-declared Services and Activities
-keep class com.pixel.buttonremapper.service.** { *; }
-keep class com.pixel.buttonremapper.ui.MainActivity { *; }
-keep class com.pixel.buttonremapper.ui.AssistTriggerActivity { *; }

# Keep enum names and valueOf/values used in SharedPreferences JSON persistence
-keep class com.pixel.buttonremapper.model.** { *; }
-keepclassmembers enum com.pixel.buttonremapper.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
