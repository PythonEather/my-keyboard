# Keep rules of the keyboard app (not used by a game app built with -Pplayer)
-keep class com.expressive.keyboard.ComposeKeyboardService { *; }
-keep class com.expressive.keyboard.MainActivity { *; }
-keep class com.anthropic.** { *; }
-keep class com.fasterxml.jackson.** { *; }
