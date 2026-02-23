package callva

import cats.effect.IO
import callva.db.Database
import callva.service.{AgentService, KbService, LlmDecision, ReasoningClient}
import munit.CatsEffectSuite

class AgentServiceSpec extends CatsEffectSuite {
  private def withDb[A](testName: String)(f: (Database, KbService) => IO[A]) = {
    val dbPath = s"jdbc:sqlite:target/test-$testName.db"
    Database.resource(dbPath).use { db =>
      val kb = new KbService(db)
      db.init *> f(db, kb)
    }
  }

  test("agent escalates when reasoning client fails") {
    val failingClient = new ReasoningClient {
      override def completeJson(systemPrompt: String, userPrompt: String): IO[Option[LlmDecision]] = IO.pure(None)
    }

    withDb("agent-fallback") { (db, kb) =>
      for {
        _ <- kb.addText("FAQ", "Preventative dentistry includes cleanings, exams, and fluoride treatment.")
        agent = new AgentService(db, kb, failingClient)
        out <- agent.runTurn("sess-test", "what is preventative dentistry")
      } yield {
        assertEquals(out.escalate, true)
        assert(out.assistantText.toLowerCase.contains("connect you with a human"))
      }
    }
  }
}
