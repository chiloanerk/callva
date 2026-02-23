package callva.db

import cats.effect.*
import cats.syntax.all.*
import callva.model.*
import doobie.*
import doobie.hikari.*
import doobie.implicits.*
import io.circe.syntax.*

trait Database {
  def init: IO[Unit]
  def getProfile: IO[BusinessProfile]
  def upsertProfile(profile: BusinessProfile): IO[Unit]
  def insertKbText(label: String, text: String): IO[Unit]
  def listKbSources: IO[List[KbSource]]
  def insertLog(entry: AgentTurnResponse, sessionId: String, userText: String): IO[Unit]
  def listLogs(limit: Int): IO[List[LogEntry]]
  def createHandoff(sessionId: String, reason: String, summary: String): IO[Unit]
}

object Database {
  def resource(dbUrl: String): Resource[IO, Database] =
    for {
      ce <- ExecutionContexts.fixedThreadPool[IO](4)
      xa <- HikariTransactor.newHikariTransactor[IO](
        driverClassName = "org.sqlite.JDBC",
        url = dbUrl,
        user = "",
        pass = "",
        connectEC = ce
      )
    } yield new LiveDatabase(xa)
}

final class LiveDatabase(xa: HikariTransactor[IO]) extends Database {
  override def init: IO[Unit] = {
    val ddl =
      sql"""
      CREATE TABLE IF NOT EXISTS business_profile (
        id INTEGER PRIMARY KEY,
        name TEXT NOT NULL,
        greeting TEXT NOT NULL,
        purpose TEXT NOT NULL,
        tone TEXT NOT NULL,
        voice TEXT NOT NULL,
        speech_rate REAL NOT NULL,
        rules TEXT NOT NULL,
        hours TEXT NOT NULL,
        contact_email TEXT NOT NULL
      );
      """.update.run *>
        sql"""
      CREATE TABLE IF NOT EXISTS kb_source (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        source_type TEXT NOT NULL,
        label TEXT NOT NULL,
        raw_text TEXT NOT NULL,
        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
      );
      """.update.run *>
        sql"""
      CREATE TABLE IF NOT EXISTS call_log (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        session_id TEXT NOT NULL,
        user_text TEXT NOT NULL,
        assistant_text TEXT NOT NULL,
        confidence REAL NOT NULL,
        escalated INTEGER NOT NULL,
        handoff_summary TEXT,
        retrieved_sources_json TEXT NOT NULL,
        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
      );
      """.update.run *>
        sql"""
      CREATE TABLE IF NOT EXISTS handoff_event (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        session_id TEXT NOT NULL,
        reason TEXT NOT NULL,
        summary TEXT NOT NULL,
        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
      );
      """.update.run

    ddl.transact(xa).void *> ensureDefaultProfile
  }

  private def ensureDefaultProfile: IO[Unit] =
    sql"SELECT COUNT(*) FROM business_profile WHERE id = 1".query[Long].unique.transact(xa).flatMap {
      case 0L =>
        val p = BusinessProfile.default
        sql"""
          INSERT INTO business_profile (id, name, greeting, purpose, tone, voice, speech_rate, rules, hours, contact_email)
          VALUES (1, ${p.name}, ${p.greeting}, ${p.purpose}, ${p.tone}, ${p.voice}, ${p.speechRate}, ${p.rules}, ${p.hours}, ${p.contactEmail})
        """.update.run.transact(xa).void
      case _ => IO.unit
    }

  override def getProfile: IO[BusinessProfile] =
    sql"""
      SELECT name, greeting, purpose, tone, voice, speech_rate, rules, hours, contact_email
      FROM business_profile WHERE id = 1
    """.query[BusinessProfile].option.transact(xa).map(_.getOrElse(BusinessProfile.default))

  override def upsertProfile(profile: BusinessProfile): IO[Unit] =
    sql"""
      INSERT INTO business_profile (id, name, greeting, purpose, tone, voice, speech_rate, rules, hours, contact_email)
      VALUES (1, ${profile.name}, ${profile.greeting}, ${profile.purpose}, ${profile.tone}, ${profile.voice}, ${profile.speechRate}, ${profile.rules}, ${profile.hours}, ${profile.contactEmail})
      ON CONFLICT(id) DO UPDATE SET
      name = excluded.name,
      greeting = excluded.greeting,
      purpose = excluded.purpose,
      tone = excluded.tone,
      voice = excluded.voice,
      speech_rate = excluded.speech_rate,
      rules = excluded.rules,
      hours = excluded.hours,
      contact_email = excluded.contact_email
    """.update.run.transact(xa).void

  override def insertKbText(label: String, text: String): IO[Unit] =
    sql"INSERT INTO kb_source (source_type, label, raw_text) VALUES ('text', $label, $text)".update.run.transact(xa).void

  override def listKbSources: IO[List[KbSource]] =
    sql"SELECT id, source_type, label, raw_text, created_at FROM kb_source ORDER BY id DESC"
      .query[KbSource]
      .to[List]
      .transact(xa)

  override def insertLog(entry: AgentTurnResponse, sessionId: String, userText: String): IO[Unit] =
    sql"""
      INSERT INTO call_log (session_id, user_text, assistant_text, confidence, escalated, handoff_summary, retrieved_sources_json)
      VALUES ($sessionId, $userText, ${entry.assistantText}, ${entry.confidence}, ${if (entry.escalate) 1 else 0}, ${entry.handoffSummary}, ${entry.sources.asJson.noSpaces})
    """.update.run.transact(xa).void

  override def listLogs(limit: Int): IO[List[LogEntry]] =
    sql"""
      SELECT id, session_id, user_text, assistant_text, confidence, escalated, handoff_summary, created_at
      FROM call_log ORDER BY id DESC LIMIT $limit
    """.query[(Long, String, String, String, Double, Int, Option[String], String)]
      .to[List]
      .map(_.map { case (id, session, user, assistant, confidence, escalated, summary, createdAt) =>
        LogEntry(id, session, user, assistant, confidence, escalated == 1, summary, createdAt)
      })
      .transact(xa)

  override def createHandoff(sessionId: String, reason: String, summary: String): IO[Unit] =
    sql"INSERT INTO handoff_event (session_id, reason, summary) VALUES ($sessionId, $reason, $summary)"
      .update
      .run
      .transact(xa)
      .void
}
