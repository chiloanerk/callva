package callva

import cats.effect.*
import callva.config.AppConfig
import callva.db.Database
import callva.http.ApiRoutes
import callva.service.{AgentService, AudioServiceSttService, AudioServiceTtsService, DisabledTtsService, FallbackSttService, KbService, OllamaClient, ShellSttService}
import org.http4s.ember.server.EmberServerBuilder

object Main extends IOApp.Simple {
  override def run: IO[Unit] = {
    val config = AppConfig.load()

    Database.resource(config.dbUrl).use { db =>
      for {
        _ <- db.init
        kb = new KbService(db)
        ollama = new OllamaClient(config)
        shellStt = new ShellSttService(config)
        audioStt = new AudioServiceSttService(config)
        stt =
          config.sttMode.toLowerCase match {
            case "audio-service" => new FallbackSttService(audioStt, shellStt)
            case _               => shellStt
          }
        tts =
          config.ttsMode.toLowerCase match {
            case "audio-service" => new AudioServiceTtsService(config)
            case _               => new DisabledTtsService()
          }
        agent = new AgentService(db, kb, ollama)
        routes = new ApiRoutes(config, db, kb, agent, ollama, stt, tts)
        _ <- EmberServerBuilder
          .default[IO]
          .withHost(com.comcast.ip4s.Host.fromString(config.host).orElse(com.comcast.ip4s.Host.fromString("0.0.0.0")).get)
          .withPort(com.comcast.ip4s.Port.fromInt(config.port).orElse(com.comcast.ip4s.Port.fromInt(8080)).get)
          .withHttpApp(routes.httpApp)
          .build
          .useForever
      } yield ()
    }
  }
}
