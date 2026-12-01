package ru.ritg.assessmentritg.data.ai

data class AiModelInfo(
    val id: String,
    val title: String,
    val description: String
)

data class MaterialSource(
    val fileName: String,
    val mimeType: String,
    val filePath: String
)

data class QuestionGenerationRequest(
    val subjectTitle: String,
    val subjectDescription: String,
    val materials: List<MaterialSource>,
    val count: Int
)

interface QuestionGenerator {
    val modelId: String
    val modelTitle: String
    suspend fun generate(request: QuestionGenerationRequest): List<String>
}
