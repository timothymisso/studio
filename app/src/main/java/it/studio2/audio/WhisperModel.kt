package it.studio2.audio

import android.content.Context
import android.os.Build
import java.io.File

enum class WhisperModel(
    val label: String,
    val downloadMb: Int,
    private val folder: String,
    val requiredSizes: Map<String, Long>,
    val sha256: String? = null,
) {
    BASE(
        "Base", 60, "whisper_base",
        mapOf("ggml-base-q5_1.bin" to 59_707_625L),
        "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
    ),
    SMALL(
        "Small", 190, "whisper_small",
        mapOf("ggml-small-q5_1.bin" to 190_085_487L),
        "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
    ),
    TURBO(
        "Turbo", 825, "whisper_model",
        mapOf(
            "encoder.onnx" to 4_540L,
            "encoder.bin" to 685_924_352L,
            "decoder.onnx" to 13_682L,
            "decoder.bin" to 295_772_160L,
        ),
    );

    val installedMb get() = (requiredSizes.values.sum() + 500_000) / 1_000_000
    fun directory(context: Context) = File(context.filesDir, folder)

    fun ready(context: Context): Boolean = requiredSizes.all { (name, size) ->
        File(directory(context), name).let { it.isFile && it.length() == size }
    }

    companion object {
        val recommended: WhisperModel
            get() = if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL.startsWith("SM8750")) TURBO else SMALL
    }
}
