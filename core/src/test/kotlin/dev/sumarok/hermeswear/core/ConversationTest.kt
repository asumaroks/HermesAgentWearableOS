package dev.sumarok.hermeswear.core

import kotlin.test.*

class ConversationTest {
    @Test fun restoresVisibleHistoryInflightAndPendingQuestions() {
        val state = Conversation.restore(json("""{"session_id":"live","stored_session_id":"saved","messages":[{"role":"user","content":"hello"},{"role":"user","content":"private scaffold","display_kind":"hidden"}],"inflight":{"user":"next","assistant":"par","streaming":true},"open_requests":[{"id":"srq-1","method":"approval","params":{"choices":["once","deny"]}}]}"""))
        assertEquals("saved", state.storedId)
        assertEquals(listOf("hello", "next", "par"), state.messages.map { it.text })
        assertTrue(state.streaming)
        assertEquals(listOf("once", "deny"), state.requests.single().choices)
    }
    @Test fun ignoresOtherSessionsAndCompletesStreamOnce() {
        var state = Conversation.restore(json("""{"session_id":"a","stored_session_id":"saved"}"""))
        state = state.event("message.delta", json("""{"session_id":"b","text":"wrong"}"""))
        assertTrue(state.messages.isEmpty())
        state = state.event("message.delta", json("""{"session_id":"a","text":"hel"}"""))
        state = state.event("message.delta", json("""{"session_id":"a","text":"lo"}"""))
        state = state.event("message.complete", json("""{"session_id":"a","text":"hello"}"""))
        assertEquals(listOf("hello"), state.messages.map { it.text })
        assertFalse(state.streaming)
    }
    @Test fun cancellationOnlyRemovesItsOwnQuestion() {
        val state = Conversation.restore(json("""{"session_id":"a","open_requests":[{"id":"one","method":"secret"},{"id":"two","method":"clarify"}]}""")).event("request.cancel", json("""{"id":"one"}"""))
        assertEquals("two", state.requests.single().id)
    }
    @Test fun restoresFallbackApprovalWithAllowedChoices() {
        val state = Conversation.restore(json("""{"session_id":"a","pending_approval":{"request_id":"req","command":"ls","choices":["deny"]}}"""))
        assertEquals(listOf("deny"), state.requests.single().choices)
        assertTrue(state.requests.single().fallback)
    }
    @Test fun keepsInterimSeparateFromFinalSegment() {
        var state = Conversation(liveId = "a")
        state = state.event("message.delta", body("text" to "Working"))
        state = state.event("message.interim", body("text" to "Working"))
        state = state.event("message.delta", body("text" to "Done"))
        state = state.event("message.complete", body("text" to "Done"))
        assertEquals(listOf("Working", "Done"), state.messages.map { it.text })
    }
    @Test fun emptyFinalPreservesInterruptedStream() {
        val state = Conversation(liveId = "a").event("message.delta", body("text" to "partial"))
            .event("message.complete", body("text" to "", "status" to "interrupted"))
        assertEquals("partial", state.messages.single().text)
        assertFalse(state.streaming)
    }
}
