package callva.http

import cats.effect.IO
import callva.config.AppConfig
import callva.db.Database
import callva.model.*
import callva.service.{AgentService, KbService, OllamaClient, OllamaDebug, SttService, TtsService}
import io.circe.Encoder
import io.circe.generic.semiauto.deriveEncoder
import io.circe.syntax.*
import org.http4s.*
import org.http4s.circe.*
import org.http4s.dsl.io.*
import org.http4s.multipart.Multipart
import org.http4s.server.middleware.CORS
import org.slf4j.LoggerFactory

import java.nio.file.Files
import scala.concurrent.duration.*
import scala.util.Random

final case class HealthResponse(
    status: String,
    modelProvider: String,
    ollamaBaseUrl: String,
    ollamaModel: String,
    sttMode: String,
    sttTimeoutSeconds: Int,
    audioServiceBaseUrl: String,
    ttsMode: String
)
object HealthResponse {
  given Encoder[HealthResponse] = deriveEncoder
}

final class ApiRoutes(config: AppConfig, db: Database, kb: KbService, agent: AgentService, ollama: OllamaClient, stt: SttService, tts: TtsService) {
  private val logger = LoggerFactory.getLogger(getClass)

  given EntityDecoder[IO, UpsertProfileRequest] = jsonOf
  given EntityDecoder[IO, TextSourceRequest] = jsonOf
  given EntityDecoder[IO, AgentTurnRequest] = jsonOf
  given EntityDecoder[IO, HandoffRequest] = jsonOf
  given EntityDecoder[IO, SpeakRequest] = jsonOf

  given EntityEncoder[IO, BusinessProfile] = jsonEncoderOf
  given EntityEncoder[IO, AgentTurnResponse] = jsonEncoderOf
  given EntityEncoder[IO, HandoffResponse] = jsonEncoderOf
  given EntityEncoder[IO, TranscribeResponse] = jsonEncoderOf
  given EntityEncoder[IO, OllamaDebug] = jsonEncoderOf
  given EntityEncoder[IO, HealthResponse] = jsonEncoderOf

  object LimitQueryParamMatcher extends OptionalQueryParamDecoderMatcher[Int]("limit")

  private val routes = HttpRoutes.of[IO] {
    case GET -> Root / "api" / "health" =>
      Ok(
        HealthResponse(
          status = "ok",
          modelProvider = "ollama",
          ollamaBaseUrl = config.ollamaBaseUrl,
          ollamaModel = config.ollamaModel,
          sttMode = config.sttMode,
          sttTimeoutSeconds = config.sttTimeoutSeconds,
          audioServiceBaseUrl = config.audioServiceBaseUrl,
          ttsMode = config.ttsMode
        )
      )

    case GET -> Root / "api" / "debug" / "ollama" / "models" =>
      ollama.debugModels.flatMap(Ok(_))

    case GET -> Root / "api" / "debug" / "ollama" / "chat-probe" =>
      ollama.debugChatProbe.flatMap(Ok(_))

    case GET -> Root / "api" / "profile" =>
      db.getProfile.flatMap(Ok(_))

    case req @ PUT -> Root / "api" / "profile" =>
      req.as[UpsertProfileRequest].flatMap(in => db.upsertProfile(in.profile) *> Ok(in.profile))

    case req @ POST -> Root / "api" / "kb" / "text" =>
      req.as[TextSourceRequest].flatMap(in => kb.addText(in.label, in.text) *> Ok())

    case POST -> Root / "api" / "kb" / "website" =>
      NotImplemented("Website crawler endpoint is planned next (full-domain + page limit).")

    case POST -> Root / "api" / "kb" / "pdf" =>
      NotImplemented("PDF ingestion endpoint is planned next.")

    case GET -> Root / "api" / "kb" / "sources" =>
      kb.listSources.flatMap(s => Ok(s.asJson))

    case req @ POST -> Root / "api" / "agent" / "turn" =>
      req.as[AgentTurnRequest].flatMap { in =>
        logger.info(s"agent_turn_start sessionId=${in.sessionId} textLen=${in.userText.length}")
        agent.runTurn(in.sessionId, in.userText).flatMap { out =>
          logger.info(
            s"agent_turn_done sessionId=${in.sessionId} confidence=${"%.2f".format(out.confidence)} escalate=${out.escalate} sources=${out.sources.size}"
          )
          Ok(out)
        }
      }

    case req @ POST -> Root / "api" / "agent" / "transcribe" =>
      req.decode[Multipart[IO]] { mp =>
        mp.parts.find(_.name.contains("audio")) match {
          case None => BadRequest("missing audio file")
          case Some(filePart) =>
            val tmpPath = Files.createTempFile("callva-audio-" + Random.alphanumeric.take(6).mkString, ".webm")
            logger.info(s"transcribe_start file=${tmpPath.toAbsolutePath} mode=${config.sttMode}")
            (filePart.body.through(fs2.io.file.Files[IO].writeAll(fs2.io.file.Path.fromNioPath(tmpPath))).compile.drain *>
              stt
                .transcribe(tmpPath)
                .timeoutTo(
                  config.sttTimeoutSeconds.seconds,
                  IO.pure(Left(s"STT timed out after ${config.sttTimeoutSeconds} seconds"))
                )
                .flatMap {
                  case Right(text) =>
                    logger.info(s"transcribe_done chars=${text.length}")
                    Ok(TranscribeResponse(text).asJson)
                  case Left(err) =>
                    logger.warn(s"transcribe_failed error=$err")
                    InternalServerError(s"Failed to transcribe audio via STT service: $err")
                }).guarantee(IO.blocking(Files.deleteIfExists(tmpPath)).void)
        }
      }

    case req @ POST -> Root / "api" / "agent" / "speak" =>
      req.as[SpeakRequest].flatMap { in =>
        tts.synthesize(in.text, in.voicePrompt).flatMap {
          case Right(audioBytes) =>
            Ok(audioBytes, Header.Raw(org.typelevel.ci.CIString("Content-Type"), "audio/wav"))
          case Left(err) =>
            logger.warn(s"speak_failed error=$err")
            InternalServerError(s"TTS failed: $err")
        }
      }

    case req @ POST -> Root / "api" / "handoff" / "simulate" =>
      req.as[HandoffRequest].flatMap(in =>
        db.createHandoff(in.sessionId, in.reason, in.summary) *> Ok(HandoffResponse("queued", "Handoff event saved locally for human follow-up."))
      )

    case GET -> Root / "api" / "logs" :? LimitQueryParamMatcher(limit) =>
      db.listLogs(limit.getOrElse(50).max(1).min(200)).flatMap(logs => Ok(logs.asJson))
  }

  val httpApp: HttpApp[IO] = CORS.policy.withAllowOriginAll(routes).orNotFound
}
