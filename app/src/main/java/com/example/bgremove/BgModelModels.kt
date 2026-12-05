package com.example.bgremove

import kotlinx.serialization.Serializable

@Serializable
enum class DetectedSubjectCategory(val label: String) {
    HUMAN("Human / Portrait"),
    ANIME("Anime / Cartoon"),
    PRODUCT_OBJECT("Product / Object"),
    GENERAL("General")
}

@Serializable
enum class BgModelRole(val label: String) {
    DETECTOR("Detector"),
    SEGMENTATION("Remover")
}

@Serializable
enum class OnnxNormalizationMode(val label: String) {
    AUTO("Auto"),
    IMAGENET("ImageNet"),
    MINUS_ONE_TO_ONE("[-1, 1]"),
    HALF_CENTERED("[-0.5, 0.5]"),
    ZERO_TO_ONE("[0, 1]");

    fun next(): OnnxNormalizationMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

@Serializable
data class OnnxModelMetadata(
    val id: String,
    val displayName: String,
    val fileName: String,
    val filePath: String = "",
    val isBuiltIn: Boolean = false,
    val fileSizeBytes: Long = 0L,
    val role: BgModelRole = BgModelRole.SEGMENTATION,
    val targetCategory: DetectedSubjectCategory = DetectedSubjectCategory.GENERAL,
    val inputSpecSummary: String = "Dynamic",
    val inputWidth: Int = 0,
    val inputHeight: Int = 0,
    val isNhwc: Boolean = false,
    val isFloat16: Boolean = false,
    val isUint8: Boolean = false,
    val normalization: OnnxNormalizationMode = OnnxNormalizationMode.AUTO,
    val addedAtMillis: Long = 0L
) {
    val formattedSize: String
        get() = when {
            fileSizeBytes <= 0L -> "Asset"
            fileSizeBytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", fileSizeBytes / (1024.0 * 1024.0))
            fileSizeBytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", fileSizeBytes / 1024.0)
            else -> "$fileSizeBytes B"
        }
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
}

data class DetectedObjectBox(
    val label: String,
    val confidence: Float,
    val box: NormalizedRect,
    val category: DetectedSubjectCategory
)

data class SubjectDetectionResult(
    val category: DetectedSubjectCategory,
    val label: String,
    val confidence: Float,
    val detectorName: String,
    val primaryBox: NormalizedRect? = null,
    val unionBox: NormalizedRect? = null,
    val boxes: List<DetectedObjectBox> = emptyList()
)

data class ImportModelsResult(
    val imported: List<OnnxModelMetadata>,
    val skippedCount: Int,
    val errorMessage: String? = null
)
