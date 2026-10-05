package dev.sumarok.hermeswear.core

import kotlin.test.*

class ContractsTest {
    @Test fun attachmentsOnlySendKeysDeclaredByHermes() {
        assertEquals(setOf("session_id", "filename", "content_base64"), attachmentParams("image.attach_bytes", "sid", "pic.jpg", "image/jpeg", "AA==").keySet())
        assertEquals(setOf("session_id", "filename", "content_base64"), attachmentParams("pdf.attach", "sid", "doc.pdf", "application/pdf", "AA==").keySet())
        assertEquals(setOf("session_id", "name", "data_url"), attachmentParams("file.attach", "sid", "doc.txt", "text/plain", "AA==").keySet())
    }
    @Test fun singleClarifyUsesAnswerAndBatchUsesQidsAndStringValues() {
        val single = Question("id", "clarify", json("""{"question":"pick","choices":["a","b"],"multi_select":true}"""))
        assertEquals("a, b", clarifyReply(single, mapOf("q1" to listOf("a", "b"))).string("answer"))
        val batch = Question("id", "clarify", json("""{"questions":[{"qid":"color","question":"pick"}]}"""))
        assertEquals("red", clarifyReply(batch, mapOf("color" to listOf("red"))).obj("answers").string("color"))
    }
    @Test fun readsProviderSlugsAndStringModelInventory() {
        val options = modelOptions(json("""{"model":"current","provider":"openai","providers":[{"slug":"openai","name":"OpenAI","models":["gpt-a","gpt-b"]},{"slug":"custom","name":"Private","models":["local"]}]}"""))
        assertEquals(listOf(ModelOption("gpt-a", "openai"), ModelOption("gpt-b", "openai"), ModelOption("local", "custom")), options)
    }
}
