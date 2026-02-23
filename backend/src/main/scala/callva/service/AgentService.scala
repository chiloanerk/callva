package callva.service

import cats.effect.IO
import callva.db.Database
import callva.model.*
import org.slf4j.LoggerFactory

final class AgentService(db: Database, kb: KbService, reasoning: ReasoningClient) {
  private val logger = LoggerFactory.getLogger(getClass)

  def runTurn(sessionId: String, userText: String): IO[AgentTurnResponse] =
    for {
      profile <- db.getProfile
      retrieved <- kb.retrieve(userText)
      _ <- IO(logger.info(s"kb_retrieval sessionId=$sessionId matched=${retrieved.size}"))
      response <-
        if (retrieved.isEmpty) IO.pure(noKnowledgeResponse(userText))
        else callModel(profile, userText, retrieved)
      _ <- db.insertLog(response, sessionId, userText)
      _ <- if (response.escalate) db.createHandoff(sessionId, "agent_escalation", response.handoffSummary.getOrElse("Escalated by policy")) else IO.unit
    } yield response

  private def callModel(profile: BusinessProfile, userText: String, snippets: List[RetrievedSource]): IO[AgentTurnResponse] = {
    val systemPrompt =
      s"""
         |You are a call-routing voice agent for ${profile.name}.
         |Follow these rules strictly:
         |1) Answer only from the provided knowledge snippets.
         |2) If snippets do not support an answer, set escalate=true.
         |3) Keep tone ${profile.tone}.
         |4) Return valid JSON only with keys: answer, confidence, escalate, handoff_summary.
         |5) confidence must be between 0 and 1.
         |6) Never fabricate pricing, policy, legal, or medical facts.
         |Business purpose: ${profile.purpose}
         |Behavior rules: ${profile.rules}
         |""".stripMargin

    val sourcesBlock = snippets.zipWithIndex
      .map { case (s, idx) => s"[${idx + 1}] ${s.label}: ${s.excerpt}" }
      .mkString("\n")

    val userPrompt =
      s"""
         |Caller message: $userText
         |
         |Knowledge snippets:
         |$sourcesBlock
         |""".stripMargin

    reasoning.completeJson(systemPrompt, userPrompt).map {
      case Some(decision) =>
        logger.info(
          s"reasoning_decision confidence=${"%.2f".format(decision.confidence)} escalate=${decision.escalate}"
        )
        val confidence = decision.confidence.max(0.0).min(1.0)
        val policyEscalate = confidence < 0.55
        AgentTurnResponse(
          transcript = userText,
          assistantText = decision.answer,
          confidence = confidence,
          escalate = decision.escalate || policyEscalate,
          handoffSummary = if (decision.escalate || policyEscalate) decision.handoffSummary.orElse(Some(s"Low confidence on customer question: $userText")) else None,
          sources = snippets
        )
      case None =>
        logger.warn("reasoning_failed_empty_response")
        AgentTurnResponse(
          transcript = userText,
          assistantText = "I need to connect you with a human teammate to make sure you get an accurate answer.",
          confidence = 0.0,
          escalate = true,
          handoffSummary = Some(s"Model call failed for question: $userText"),
          sources = snippets
        )
    }
  }

  private def noKnowledgeResponse(userText: String): AgentTurnResponse =
    AgentTurnResponse(
      transcript = userText,
      assistantText = "I do not have enough approved knowledge to answer that yet. I will escalate this to a human teammate.",
      confidence = 0.0,
      escalate = true,
      handoffSummary = Some(s"No KB match for question: $userText"),
      sources = Nil
    )
}
