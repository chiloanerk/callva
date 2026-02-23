package callva.service

import cats.effect.IO
import callva.db.Database
import callva.model.RetrievedSource

import scala.util.matching.Regex

final class KbService(db: Database) {
  def addText(label: String, text: String): IO[Unit] = db.insertKbText(label, text)

  def listSources = db.listKbSources

  def retrieve(query: String, topK: Int = 4): IO[List[RetrievedSource]] =
    db.listKbSources.map { sources =>
      val queryTerms = tokenize(query)
      val scored = for {
        s <- sources
        chunk <- chunkText(s.text, 700)
        score = overlapScore(queryTerms, tokenize(chunk))
        if score > 0
      } yield RetrievedSource(s.id, s.label, chunk.take(260), score)

      scored.sortBy(-_.score).take(topK)
    }

  private def chunkText(text: String, chunkSize: Int): List[String] =
    text.grouped(chunkSize).toList

  private val nonWord: Regex = "[^a-z0-9 ]".r
  private def tokenize(text: String): Set[String] =
    nonWord
      .replaceAllIn(text.toLowerCase, " ")
      .split("\\s+")
      .toList
      .filter(_.length > 2)
      .toSet

  private def overlapScore(q: Set[String], d: Set[String]): Double = {
    if (q.isEmpty || d.isEmpty) 0.0
    else {
      val overlap = q.intersect(d).size.toDouble
      overlap / math.sqrt(q.size.toDouble * d.size.toDouble)
    }
  }
}
