# Test versions (alpha, beta): keep the real class and method names so a stack trace in the slow-frame log can be read.
# Shrinking and optimization stay on.
-dontobfuscate
# beta 85: Diagnostics reads whether the baseline profile was compiled (by reflection)
-keep class androidx.profileinstaller.ProfileVerifier { *; }
-keep class androidx.profileinstaller.ProfileVerifier$CompilationStatus { *; }
