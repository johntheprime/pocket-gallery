# ML Kit models/native libs must survive R8 (bundled OCR engine).
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text.** { *; }
