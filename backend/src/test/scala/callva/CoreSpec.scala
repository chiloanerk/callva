package callva

import callva.db.Database
import callva.service.KbService
import munit.CatsEffectSuite

class CoreSpec extends CatsEffectSuite {

  private def withDb[A](testName: String)(f: (callva.db.Database, KbService) => cats.effect.IO[A]) = {
    val dbPath = s"jdbc:sqlite:target/test-$testName.db"
    Database.resource(dbPath).use { db =>
      val kb = new KbService(db)
      db.init *> f(db, kb)
    }
  }

  test("database init creates default business profile") {
    withDb("default-profile") { (db, _) =>
      db.getProfile.map { profile =>
        assertEquals(profile.name, "Demo Business")
        assert(profile.rules.toLowerCase.contains("strictly answer"))
      }
    }
  }

  test("kb retrieval returns matching source for query terms") {
    withDb("kb-retrieve") { (_, kb) =>
      for {
        _ <- kb.addText("Pricing", "Our basic cleaning package starts at 99 dollars and includes two rooms.")
        _ <- kb.addText("Hours", "We are open weekdays from 9am to 5pm.")
        results <- kb.retrieve("what is your cleaning package price", topK = 2)
      } yield {
        assert(results.nonEmpty)
        assertEquals(results.head.label, "Pricing")
      }
    }
  }
}
