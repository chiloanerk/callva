package callva.service

import cats.effect.IO
import callva.config.AppConfig
import org.slf4j.LoggerFactory

import java.io.{BufferedReader, InputStream, InputStreamReader}
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import scala.jdk.CollectionConverters.*

trait SttService {
  def transcribe(audioPath: Path): IO[Either[String, String]]
}

final class ShellSttService(config: AppConfig) extends SttService {
  private val logger = LoggerFactory.getLogger(getClass)

  override def transcribe(audioPath: Path): IO[Either[String, String]] = IO.blocking {
    config.sttMode.toLowerCase match {
      case "disabled" => Left("STT_MODE is disabled")
      case "faster-whisper" | "whispercpp" | "whisper-cpp" =>
        val cmd = renderCommand(config.sttCommand, audioPath)
        logger.info(s"stt_command_start mode=${config.sttMode} cmd='${cmd.mkString(" ")}'")
        runCommand(cmd, config.sttTimeoutSeconds)
      case other => Left(s"Unsupported STT_MODE: $other")
    }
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
