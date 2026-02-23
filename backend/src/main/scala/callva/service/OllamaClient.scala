package callva.service

import cats.effect.IO
import callva.config.AppConfig
import io.circe.*
import io.circe.generic.semiauto.*
import io.circe.parser.*
import io.circe.syntax.*

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets

final case class OllamaDebug(status: Int, body: String)
object OllamaDebug {
  given Encoder[OllamaDebug] = deriveEncoder
}

final class OllamaClient(config: AppConfig) extends ReasoningClient {
  private val client = HttpClient.newHttpClient()

  override def completeJson(systemPrompt: String, userPrompt: String): IO[Option[LlmDecision]] = IO.blocking {
    val payload = Json.obj(
      "model" -> Json.fromString(config.ollamaModel),
      "stream" -> Json.fromBoolean(false),
      "messages" -> Json.arr(
        Json.obj("role" -> Json.fromString("system"), "content" -> Json.fromString(systemPrompt)),
        Json.obj("role" -> Json.fromString("user"), "content" -> Json.fromString(userPrompt))
      ),
      "format" -> Json.fromString("json"),
      "options" -> Json.obj(
        "temperature" -> Json.fromDoubleOrNull(0.2)
      )
    )

    val req = HttpRequest.newBuilder()
      .uri(URI.create(s"${config.ollamaBaseUrl}/api/chat"))
      .header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(payload.noSpaces, StandardCharsets.UTF_8))
      .build()

    val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
    if (resp.statusCode() / 100 != 2) None
    else OllamaClient.parseDecisionFromChatBody(resp.body())
  }.handleError(_ => None)

  def debugModels: IO[OllamaDebug] = IO.blocking {
    val req = HttpRequest.newBuilder()
      .uri(URI.create(s"${config.ollamaBaseUrl}/api/tags"))
      .GET()
      .build()
    val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
    OllamaDebug(resp.statusCode(), resp.body())
  }

  def debugChatProbe: IO[OllamaDebug] = IO.blocking {
    val payload = Json.obj(
      "model" -> Json.fromString(config.ollamaModel),
      "stream" -> Json.fromBoolean(false),
      "messages" -> Json.arr(
        Json.obj("role" -> Json.fromString("system"), "content" -> Json.fromString("You are a health probe.")),
        Json.obj("role" -> Json.fromString("user"), "content" -> Json.fromString("Reply with OK"))
      )
    )

    val req = HttpRequest.newBuilder()
      .uri(URI.create(s"${config.ollamaBaseUrl}/api/chat"))
      .header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(payload.noSpaces, StandardCharsets.UTF_8))
      .build()

    val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
    OllamaDebug(resp.statusCode(), resp.body())
  }
}

object OllamaClient {
  def parseDecisionFromChatBody(rawBody: String): Option[LlmDecision] = {
    for {
      root <- parse(rawBody).toOption
      content <- root.hcursor.downField("message").get[String]("content").toOption
      decisionJson <- parse(content).toOption
      answer <- decisionJson.hcursor.get[String]("answer").toOption
      confidence <- decisionJson.hcursor.get[Double]("confidence").toOption
      escalate <- decisionJson.hcursor.get[Boolean]("escalate").toOption
    } yield LlmDecision(
      answer = answer,
      confidence = confidence,
      escalate = escalate,
      handoffSummary = decisionJson.hcursor.get[String]("handoff_summary").toOption.filter(_.nonEmpty)
    )
  }
}
