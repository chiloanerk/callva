package callva.model

import io.circe.{Decoder, Encoder}
import io.circe.generic.semiauto.*

final case class BusinessProfile(
    name: String,
    greeting: String,
    purpose: String,
    tone: String,
    voice: String,
    speechRate: Double,
    rules: String,
    hours: String,
    contactEmail: String
)

object BusinessProfile {
  val default: BusinessProfile = BusinessProfile(
    name = "Demo Business",
    greeting = "Thanks for calling Demo Business. How can I help today?",
    purpose = "Answer customer questions using the approved knowledge base.",
    tone = "professional and warm",
    voice = "default",
    speechRate = 1.0,
    rules = "Strictly answer from provided knowledge snippets. If unsure, escalate.",
    hours = "Mon-Fri 9am-5pm",
    contactEmail = "owner@example.com"
  )

  given Encoder[BusinessProfile] = deriveEncoder
  given Decoder[BusinessProfile] = deriveDecoder
}

final case class UpsertProfileRequest(profile: BusinessProfile)
object UpsertProfileRequest {
  given Encoder[UpsertProfileRequest] = deriveEncoder
  given Decoder[UpsertProfileRequest] = deriveDecoder
}

final case class TextSourceRequest(label: String, text: String)
object TextSourceRequest {
  given Encoder[TextSourceRequest] = deriveEncoder
  given Decoder[TextSourceRequest] = deriveDecoder
}

final case class KbSource(id: Long, sourceType: String, label: String, text: String, createdAt: String)
object KbSource {
  given Encoder[KbSource] = deriveEncoder
  given Decoder[KbSource] = deriveDecoder
}

final case class AgentTurnRequest(sessionId: String, userText: String)
object AgentTurnRequest {
  given Encoder[AgentTurnRequest] = deriveEncoder
  given Decoder[AgentTurnRequest] = deriveDecoder
}

final case class RetrievedSource(id: Long, label: String, excerpt: String, score: Double)
object RetrievedSource {
  given Encoder[RetrievedSource] = deriveEncoder
  given Decoder[RetrievedSource] = deriveDecoder
}

final case class AgentTurnResponse(
    transcript: String,
    assistantText: String,
    confidence: Double,
    escalate: Boolean,
    handoffSummary: Option[String],
    sources: List[RetrievedSource]
)
object AgentTurnResponse {
  given Encoder[AgentTurnResponse] = deriveEncoder
  given Decoder[AgentTurnResponse] = deriveDecoder
}

final case class HandoffRequest(sessionId: String, reason: String, summary: String)
object HandoffRequest {
  given Encoder[HandoffRequest] = deriveEncoder
  given Decoder[HandoffRequest] = deriveDecoder
}

final case class HandoffResponse(status: String, message: String)
object HandoffResponse {
  given Encoder[HandoffResponse] = deriveEncoder
  given Decoder[HandoffResponse] = deriveDecoder
}

final case class LogEntry(
    id: Long,
    sessionId: String,
    userText: String,
    assistantText: String,
    confidence: Double,
    escalated: Boolean,
    handoffSummary: Option[String],
    createdAt: String
)
object LogEntry {
  given Encoder[LogEntry] = deriveEncoder
  given Decoder[LogEntry] = deriveDecoder
}

final case class TranscribeResponse(transcript: String)
object TranscribeResponse {
  given Encoder[TranscribeResponse] = deriveEncoder
  given Decoder[TranscribeResponse] = deriveDecoder
}

final case class SpeakRequest(text: String, voicePrompt: Option[String] = None)
object SpeakRequest {
  given Encoder[SpeakRequest] = deriveEncoder
  given Decoder[SpeakRequest] = deriveDecoder
}
