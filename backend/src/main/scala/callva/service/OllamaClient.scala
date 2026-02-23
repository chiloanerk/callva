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
    def mkPayload(prompt: String, forceJson: Boolean): Json = Json.obj(
      "model" -> Json.fromString(config.ollamaModel),
      "stream" -> Json.fromBoolean(false),
      "messages" -> Json.arr(
        Json.obj("role" -> Json.fromString("system"), "content" -> Json.fromString(systemPrompt)),
        Json.obj("role" -> Json.fromString("user"), "content" -> Json.fromString(prompt))
      ),
      "format" -> (if (forceJson) Json.fromString("json") else Json.Null),
      "options" -> Json.obj(
        "temperature" -> Json.fromDoubleOrNull(0.2)
      )
    )

    def send(payload: Json): Option[LlmDecision] = {
      val req = HttpRequest.newBuilder()
        .uri(URI.create(s"${config.ollamaBaseUrl}/api/chat"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(payload.noSpaces, StandardCharsets.UTF_8))
        .build()
      val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
      if (resp.statusCode() / 100 != 2) None
      else OllamaClient.parseDecisionFromChatBody(resp.body())
    }

    val first = send(mkPayload(userPrompt, forceJson = true))
    first.orElse {
      val strictPrompt =
        userPrompt + "\n\nReturn ONLY valid minified JSON with keys: answer,confidence,escalate,handoff_summary."
      send(mkPayload(strictPrompt, forceJson = true))
    }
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
      decisionJson <- parse(content).toOption.orElse(extractFirstJsonObject(content).flatMap(parse(_).toOption))
      decision <- decodeDecision(decisionJson)
    } yield decision
  }

  private def decodeDecision(json: Json): Option[LlmDecision] = {
    val c = json.hcursor
    val answer = c.get[String]("answer").toOption
    val confidence =
      c.get[Double]("confidence").toOption.orElse {
        c.get[String]("confidence").toOption.flatMap(_.replace(',', '.').toDoubleOption)
      }
    val escalate =
      c.get[Boolean]("escalate").toOption.orElse {
        c.get[String]("escalate").toOption.map(_.trim.toLowerCase).collect {
          case "true"  => true
          case "false" => false
        }
      }

    for {
      a <- answer
      conf <- confidence
      esc <- escalate
    } yield LlmDecision(
      answer = a,
      confidence = conf,
      escalate = esc,
      handoffSummary = c.get[String]("handoff_summary").toOption.filter(_.nonEmpty)
    )
  }

  private def extractFirstJsonObject(text: String): Option[String] = {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start >= 0 && end > start) Some(text.substring(start, end + 1)) else None
  }
}
