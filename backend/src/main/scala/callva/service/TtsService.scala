package callva.service

import cats.effect.IO
import callva.config.AppConfig
import org.slf4j.LoggerFactory

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.util.UUID

trait TtsService {
  def synthesize(text: String, voicePrompt: Option[String]): IO[Either[String, Array[Byte]]]
}

final class AudioServiceTtsService(config: AppConfig) extends TtsService {
  private val logger = LoggerFactory.getLogger(getClass)
  private val client = HttpClient.newHttpClient()

  override def synthesize(text: String, voicePrompt: Option[String]): IO[Either[String, Array[Byte]]] = IO.blocking {
    val boundary = s"----CallvaTts${UUID.randomUUID().toString.replace("-", "")}" 

    val fields = List(
      "text" -> text,
      "voice_prompt" -> voicePrompt.getOrElse("Perform TTS. Use the US female voice.")
    )

    val body = fields
      .map { case (name, value) =>
        s"--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
      }
      .mkString("", "", s"--$boundary--\r\n")
      .getBytes(StandardCharsets.UTF_8)

    val req = HttpRequest.newBuilder()
      .uri(URI.create(s"${config.audioServiceBaseUrl}/tts"))
      .header("Content-Type", s"multipart/form-data; boundary=$boundary")
      .POST(HttpRequest.BodyPublishers.ofByteArray(body))
      .build()

    val resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray())
    if (resp.statusCode() / 100 == 2) Right(resp.body())
    else Left(s"audio-service tts returned ${resp.statusCode()}: ${new String(resp.body(), StandardCharsets.UTF_8).take(300)}")
  }.handleError { e =>
    logger.warn(s"tts_audio_service_exception error=${e.getMessage}")
    Left(s"audio-service tts exception: ${e.getMessage}")
  }
}

final class DisabledTtsService extends TtsService {
  override def synthesize(text: String, voicePrompt: Option[String]): IO[Either[String, Array[Byte]]] =
    IO.pure(Left("TTS is disabled"))
}
