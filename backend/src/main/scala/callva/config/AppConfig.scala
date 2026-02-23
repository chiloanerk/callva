package callva.config

import java.nio.file.{Files, Path, Paths}

final case class AppConfig(
    host: String,
    port: Int,
    dbUrl: String,
    ollamaBaseUrl: String,
    ollamaModel: String,
    sttMode: String,
    sttCommand: String,
    sttModel: String,
    sttTimeoutSeconds: Int,
    audioServiceBaseUrl: String,
    ttsMode: String,
    corsOrigin: String
)

object AppConfig {
  private val dotenv: Map[String, String] = loadDotenv()

  def load(): AppConfig =
    AppConfig(
      host = read("APP_HOST", "0.0.0.0"),
      port = readInt("APP_PORT", 8080),
      dbUrl = read("APP_DB_URL", "jdbc:sqlite:data/callva.db"),
      ollamaBaseUrl = read("OLLAMA_BASE_URL", "http://localhost:11434"),
      ollamaModel = read("OLLAMA_MODEL", "hf.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF"),
      sttMode = read("STT_MODE", "faster-whisper"),
      sttCommand = read("STT_COMMAND", "python3 scripts/stt_faster_whisper.py --input {input}"),
      sttModel = read("STT_MODEL", "small"),
      sttTimeoutSeconds = readInt("STT_TIMEOUT_SECONDS", 45),
      audioServiceBaseUrl = read("AUDIO_SERVICE_BASE_URL", "http://localhost:8090"),
      ttsMode = read("TTS_MODE", "macos_say"),
      corsOrigin = read("CORS_ORIGIN", "http://localhost:5173")
    )

  private def read(key: String, default: String): String =
    sys.env.get(key).orElse(dotenv.get(key)).getOrElse(default)

  private def readInt(key: String, default: Int): Int =
    read(key, default.toString).toIntOption.getOrElse(default)

  private def loadDotenv(): Map[String, String] = {
    // Load root-level .env files when running from backend/ and also support running from repo root.
    val candidates = List(
      Paths.get(".env"),
      Paths.get(".env.local"),
      Paths.get("..", ".env"),
      Paths.get("..", ".env.local")
    )

    candidates.foldLeft(Map.empty[String, String]) { (acc, path) =>
      if (Files.isRegularFile(path)) acc ++ parseEnvFile(path) else acc
    }
  }

  private def parseEnvFile(path: Path): Map[String, String] = {
    val lines = Files.readAllLines(path)
    val out = scala.collection.mutable.Map.empty[String, String]

    lines.forEach { raw =>
      val line = raw.trim
      if (line.nonEmpty && !line.startsWith("#")) {
        val normalized = if (line.startsWith("export ")) line.drop(7).trim else line
        val idx = normalized.indexOf('=')
        if (idx > 0) {
          val key = normalized.substring(0, idx).trim
          val value = normalized.substring(idx + 1).trim
          out.update(key, stripQuotes(value))
        }
      }
    }

    out.toMap
  }

  private def stripQuotes(in: String): String =
    if ((in.startsWith("\"") && in.endsWith("\"")) || (in.startsWith("'") && in.endsWith("'")))
      in.substring(1, in.length - 1)
    else in
}
