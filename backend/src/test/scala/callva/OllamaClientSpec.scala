package callva

import callva.service.OllamaClient
import munit.FunSuite

class OllamaClientSpec extends FunSuite {
  test("parseDecisionFromChatBody extracts structured decision") {
    val body =
      """
        |{
        |  "message": {
        |    "role": "assistant",
        |    "content": "{\"answer\":\"Preventative dentistry includes cleanings and screenings.\",\"confidence\":0.88,\"escalate\":false,\"handoff_summary\":\"\"}"
        |  }
        |}
        |""".stripMargin

    val parsed = OllamaClient.parseDecisionFromChatBody(body)
    assert(parsed.nonEmpty)
    assertEquals(parsed.get.escalate, false)
    assertEquals(parsed.get.confidence, 0.88)
  }

  test("parseDecisionFromChatBody returns none for non-json assistant content") {
    val body =
      """
        |{
        |  "message": {
        |    "role": "assistant",
        |    "content": "plain text only"
        |  }
        |}
        |""".stripMargin

    assertEquals(OllamaClient.parseDecisionFromChatBody(body), None)
  }

  test("parseDecisionFromChatBody extracts embedded json from mixed text") {
    val body =
      """
        |{
        |  "message": {
        |    "role": "assistant",
        |    "content": "Sure. {\"answer\":\"Teeth cleaning removes plaque and tartar.\",\"confidence\":\"0,91\",\"escalate\":\"false\",\"handoff_summary\":\"\"}"
        |  }
        |}
        |""".stripMargin

    val parsed = OllamaClient.parseDecisionFromChatBody(body)
    assert(parsed.nonEmpty)
    assertEquals(parsed.get.escalate, false)
    assertEquals(parsed.get.confidence, 0.91)
  }
}
