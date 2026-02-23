package callva.service

import cats.effect.IO

trait ReasoningClient {
  def completeJson(systemPrompt: String, userPrompt: String): IO[Option[LlmDecision]]
}
