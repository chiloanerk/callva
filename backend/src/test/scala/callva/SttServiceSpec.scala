package callva

import callva.config.AppConfig
import callva.service.ShellSttService
import munit.CatsEffectSuite

import java.nio.file.Files

class SttServiceSpec extends CatsEffectSuite {
  test("stt service returns error when mode disabled") {
    val cfg = AppConfig(
      host = "0.0.0.0",
      port = 8080,
      dbUrl = "jdbc:sqlite:target/test-stt.db",
      ollamaBaseUrl = "http://localhost:11434",
      ollamaModel = "test",
      sttMode = "disabled",
      sttCommand = "echo hello",
      sttModel = "small",
      sttTimeoutSeconds = 45,
      ttsMode = "macos_say",
      corsOrigin = "http://localhost:5173"
    )

    val svc = new ShellSttService(cfg)
    val tmp = Files.createTempFile("stt-test", ".webm")
    svc.transcribe(tmp).map { res =>
      assert(res.isLeft)
      assert(res.left.toOption.get.toLowerCase.contains("disabled"))
    }
  }

  test("stt service returns unsupported mode error") {
    val cfg = AppConfig(
      host = "0.0.0.0",
      port = 8080,
      dbUrl = "jdbc:sqlite:target/test-stt.db",
      ollamaBaseUrl = "http://localhost:11434",
      ollamaModel = "test",
      sttMode = "unknown-mode",
      sttCommand = "echo hello",
      sttModel = "small",
      sttTimeoutSeconds = 45,
      ttsMode = "macos_say",
      corsOrigin = "http://localhost:5173"
    )

    val svc = new ShellSttService(cfg)
    val tmp = Files.createTempFile("stt-test", ".webm")
    svc.transcribe(tmp).map { res =>
      assert(res.isLeft)
      assert(res.left.toOption.get.contains("Unsupported STT_MODE"))
    }
  }
}
