package callva

import callva.config.AppConfig
import callva.service.{FallbackSttService, ShellSttService, SttService}
import munit.CatsEffectSuite

import java.nio.file.Files

class SttServiceSpec extends CatsEffectSuite {
  test("shell stt service returns transcript when command succeeds") {
    val cfg = AppConfig(
      host = "0.0.0.0",
      port = 8080,
      dbUrl = "jdbc:sqlite:target/test-stt.db",
      ollamaBaseUrl = "http://localhost:11434",
      ollamaModel = "test",
      sttMode = "faster-whisper",
      sttCommand = "echo hello",
      sttModel = "small",
      sttTimeoutSeconds = 45,
      audioServiceBaseUrl = "http://localhost:8090",
      ttsMode = "macos_say",
      corsOrigin = "http://localhost:5173"
    )

    val svc = new ShellSttService(cfg)
    val tmp = Files.createTempFile("stt-test", ".webm")
    svc.transcribe(tmp).map { res =>
      assertEquals(res, Right("hello"))
    }
  }

  test("fallback stt uses secondary service when primary fails") {
    val primary = new SttService {
      override def transcribe(audioPath: java.nio.file.Path) = cats.effect.IO.pure(Left("primary failed"))
    }
    val secondary = new SttService {
      override def transcribe(audioPath: java.nio.file.Path) = cats.effect.IO.pure(Right("hello world"))
    }
    val svc = new FallbackSttService(primary, secondary)
    val tmp = Files.createTempFile("stt-test", ".webm")
    svc.transcribe(tmp).map(res => assertEquals(res, Right("hello world")))
  }
}
