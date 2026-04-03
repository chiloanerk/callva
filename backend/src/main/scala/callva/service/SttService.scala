package callva.service

import cats.effect.IO
import callva.config.AppConfig
import io.circe.parser.parse
import org.slf4j.LoggerFactory

import java.io.{BufferedReader, InputStream, InputStreamReader}
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.UUID
import scala.jdk.CollectionConverters.*

trait SttService {
  def transcribe(audioPath: Path): IO[Either[String, String]]
}

final class FallbackSttService(primary: SttService, fallback: SttService) extends SttService {
  private val logger = LoggerFactory.getLogger(getClass)
  override def transcribe(audioPath: Path): IO[Either[String, String]] =
    primary.transcribe(audioPath).flatMap {
      case ok @ Right(_) => IO.pure(ok)
      case Left(err) =>
        logger.warn(s"stt_primary_failed fallback=true error=$err")
        fallback.transcribe(audioPath)
    }
}

final class AudioServiceSttService(config: AppConfig) extends SttService {
  private val logger = LoggerFactory.getLogger(getClass)
  private val client = HttpClient
    .newBuilder()
    .connectTimeout(Duration.ofSeconds(math.max(2, config.sttTimeoutSeconds / 3)))
    .build()

  override def transcribe(audioPath: Path): IO[Either[String, String]] = IO.blocking {
    val boundary = s"----CallvaAudioService${UUID.randomUUID().toString.replace("-", "")}"
    val audioBytes = java.nio.file.Files.readAllBytes(audioPath)

    val start =
      s"--$boundary\r\n" +
        "Content-Disposition: form-data; name=\"audio\"; filename=\"input.webm\"\r\n" +
        "Content-Type: audio/webm\r\n\r\n"
    val end = s"\r\n--$boundary--\r\n"
    val body = start.getBytes(StandardCharsets.UTF_8) ++ audioBytes ++ end.getBytes(StandardCharsets.UTF_8)

    val req = HttpRequest.newBuilder()
      .uri(URI.create(s"${config.audioServiceBaseUrl}/asr"))
      .header("Content-Type", s"multipart/form-data; boundary=$boundary")
      .timeout(Duration.ofSeconds(config.sttTimeoutSeconds.toLong))
      .POST(HttpRequest.BodyPublishers.ofByteArray(body))
      .build()

    val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
    if (resp.statusCode() / 100 != 2) {
      Left(s"audio-service returned status ${resp.statusCode()}: ${resp.body().take(300)}")
    } else {
      parse(resp.body()).toOption
        .flatMap(_.hcursor.get[String]("transcript").toOption)
        .filter(_.nonEmpty)
        .toRight("audio-service returned empty transcript")
    }
  }.handleError { e =>
    logger.warn(s"stt_audio_service_exception error=${e.getMessage}")
    Left(s"audio-service exception: ${e.getMessage}")
  }
}

final class ShellSttService(config: AppConfig) extends SttService {
  private val logger = LoggerFactory.getLogger(getClass)

  override def transcribe(audioPath: Path): IO[Either[String, String]] = IO.blocking {
    val cmd = renderCommand(config.sttCommand, audioPath)
    logger.info(s"stt_command_start mode=shell cmd='${cmd.mkString(" ")}'")
    runCommand(cmd, config.sttTimeoutSeconds)
  }

  private def renderCommand(template: String, inputPath: Path): List[String] =
    template
      .replace("{input}", inputPath.toAbsolutePath.toString)
      .split("\\s+")
      .toList
      .filter(_.nonEmpty)

  private def runCommand(command: List[String], timeoutSeconds: Int): Either[String, String] = {
    val pb = new ProcessBuilder(command.asJava)
    pb.directory(new java.io.File("."))
    val proc = pb.start()

    val outRef = new java.util.concurrent.atomic.AtomicReference("")
    val errRef = new java.util.concurrent.atomic.AtomicReference("")

    def readAll(in: InputStream): String = {
      val reader = new BufferedReader(new InputStreamReader(in))
      val sb = new StringBuilder
      var line: String | Null = reader.readLine()
      while (line != null) {
        sb.append(line).append("\n")
        line = reader.readLine()
      }
      sb.toString
    }

    val tOut = new Thread(() => outRef.set(readAll(proc.getInputStream)), "stt-stdout-reader")
    val tErr = new Thread(() => errRef.set(readAll(proc.getErrorStream)), "stt-stderr-reader")
    tOut.start()
    tErr.start()

    val finished = proc.waitFor(timeoutSeconds.toLong, TimeUnit.SECONDS)
    if (!finished) {
      proc.destroyForcibly()
      logger.warn(s"stt_command_timeout after=${timeoutSeconds}s")
      Left(s"STT command timed out after ${timeoutSeconds} seconds")
    } else {
      tOut.join(1000)
      tErr.join(1000)
      val exit = proc.exitValue()
      val stdout = outRef.get().trim
      val stderr = errRef.get().trim
      if (exit == 0) {
        logger.info(s"stt_command_done exit=0 chars=${stdout.length}")
        if (stdout.isEmpty) Left("STT command returned empty transcript") else Right(stdout)
      } else {
        logger.warn(s"stt_command_failed exit=$exit stderr='$stderr'")
        Left(s"STT command failed (exit=$exit): $stderr")
      }
    }
  }
}
