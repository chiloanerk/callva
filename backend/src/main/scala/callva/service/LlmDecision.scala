package callva.service

final case class LlmDecision(
    answer: String,
    confidence: Double,
    escalate: Boolean,
    handoffSummary: Option[String]
)
