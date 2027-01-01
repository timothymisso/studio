# =============================================================================
# Studio v2 — ProGuard/R8 rules
# R8 (minify) è abilitato nel release build: queste keep rules proteggono le
# librerie che usano riflessione o serializzazione a runtime.
# =============================================================================

# ── kotlinx.serialization ──────────────────────────────────────────────────
# I @Serializable dell'app (entità Room, DTO chat, Backup) usano serializer
# generati dal plugin: R8 deve conservarli.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class it.studio2.**$$serializer { *; }
-keepclassmembers class it.studio2.** {
    *** Companion;
}
-keepclasseswithmembers class it.studio2.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ── PDFBox (pdfbox-android) ───────────────────────────────────────────────
# Usa riflessione/ServiceLoader internamente: non strippare le classi.
-keep class org.apache.pdfbox.** { *; }
-keep class com.tom_roush.** { *; }
-dontwarn org.apache.pdfbox.**
-dontwarn com.tom_roush.**

# ── OkHttp / Okio ──────────────────────────────────────────────────────────
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep class okio.** { *; }

# ── Coroutines (segnature di debug; nessuna classe da tenere obbligatoria) ──
-dontwarn kotlinx.coroutines.**

# ── ONNX Runtime + QNN (Whisper locale) ────────────────────────────────────
# Il binding JNI risolve classi/metodi Java per nome: non strippare.
-keep class ai.onnxruntime.** { *; }
-keep class ai.onnxruntime.qnnpluginep.** { *; }
-dontwarn ai.onnxruntime.**
-dontwarn com.qualcomm.**
-keep class org.jtransforms.** { *; }
-keep class pl.edu.icm.jlargearrays.** { *; }

# ── JLargeArrays (usato da JTransforms) ────────────────────────────────────
# Riferimenti opzionali a classi dell'JDK interno non presenti su Android.
-dontwarn com.sun.xml.internal.ws.encoding.soap.SerializationException
-dontwarn sun.misc.Cleaner
