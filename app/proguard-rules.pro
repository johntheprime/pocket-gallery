# The MIUI root OCR helper is run via app_process from this APK and looked up
# by its fixed class name/main method; R8 must keep it and its nested context.
-keep class com.pocketgallery.data.ocr.MiuiOcrHelper { *; }
-keep class com.pocketgallery.data.ocr.MiuiOcrHelper$* { *; }

# ML Kit models/native libs must survive R8 (bundled OCR engine).
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text.** { *; }

# ONNX Runtime uses JNI to call back into Java classes by name (e.g. TensorInfo).
-keep class ai.onnxruntime.** { *; }

# Rule payloads are persisted as Gson JSON in Room columns. Renaming fields or
# removing enum constants makes existing rules undecodable — and an empty
# decode matches everything (dangerous with DELETE actions). Keep the models,
# their enum names, and Gson's reflective signatures.
-keep class com.pocketgallery.data.rules.** { *; }
-keep enum com.pocketgallery.data.model.** { *; }
-keepclassmembers enum * { *; }
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
