package com.appthere.loki.text

import com.appthere.loki.kit.*

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommentsPaneTest {
    private val cards = parseComments(Json.parseToJsonElement("""[
        {"anchor":{"off":9,"path":[0],"story":"body"},"author":"Ann","date":"2026-11-08T14:30:07Z","id":0,"parent":null,"resolved":false,"text":"First"},
        {"anchor":null,"author":"Bob","date":"2026-11-08T15:00:00Z","id":1,"parent":0,"resolved":false,"text":"Reply"},
        {"anchor":{"off":3,"path":[2],"story":"body"},"author":"Ann","date":"x","id":2,"parent":null,"resolved":true,"text":"Second"},
        {"anchor":null,"author":"Cy","date":"","id":3,"parent":1,"resolved":false,"text":"Reply to reply"},
        {"id":4,"parent":99,"text":"Orphan"},{"author":"no id"},"x"]"""))

    @Test
    fun parsesAndSkipsBadRows() {
        assertEquals(listOf(0, 1, 2, 3, 4), cards.map { it.id })
        assertNull(cards[0].parent)
        assertEquals(0, cards[1].parent)
        assertTrue(cards[2].resolved)
        assertNull(cards[1].anchor)
        assertEquals(0, parseComments(null).size)
    }

    @Test
    fun groupsRepliesUnderTheirRoot() {
        val ts = commentThreads(cards)
        assertEquals(listOf(0, 2, 4), ts.map { it.root.id })
        // A reply to a reply joins the root's thread, in order.
        assertEquals(listOf(1, 3), ts[0].replies.map { it.id })
        assertEquals(0, ts[1].replies.size)
    }

    @Test
    fun aCycleDoesNotHang() {
        val loop = parseComments(Json.parseToJsonElement("""[{"id":1,"parent":2,"text":"a"},{"id":2,"parent":1,"text":"b"}]"""))
        // Whatever it makes of malformed data, it returns.
        commentThreads(loop)
    }

    /** A comment shows the local time the engine binding gives it (#234), and the time as written when it has none. */
    @Test
    fun dates() {
        val shown = parseComments(Json.parseToJsonElement("""[{"id":0,"date":"2026-11-08T14:30:07Z","when":"2026-11-08 09:30"},{"id":1,"date":"yesterday","when":""}]"""))
        assertEquals(listOf("2026-11-08 09:30", "yesterday"), shown.map { it.date })
    }

    /** A resolved thread is read-only (#101): its comment offers Reopen and Delete, its replies Delete, none Edit. */
    @Test
    fun aResolvedThreadIsReadOnly() {
        val (open, resolved) = commentThreads(cards).let { it[0] to it[1] }
        val reply = open.replies[0]
        assertTrue(CommentAction.Edit in commentActions(open.root, open) && CommentAction.Resolve in commentActions(open.root, open))
        assertTrue(CommentAction.Edit in commentActions(reply, open), "a reply in an open thread can be edited")
        val root = commentActions(resolved.root, resolved)
        assertTrue(CommentAction.Edit !in root && CommentAction.Reopen in root && CommentAction.Delete in root, "$root")
        val resolvedReply = commentActions(reply, CommentThread(resolved.root, listOf(reply)))
        assertEquals(setOf(CommentAction.Delete), resolvedReply.toSet(), "a reply in a resolved thread")
    }

    /** Resolving keeps what was typed (#101): edits in progress are saved and a typed reply posted, then the thread resolved. */
    @Test
    fun resolvingWritesWhatWasTypedFirst() {
        val open = commentThreads(cards)[0]
        fun ids(steps: List<DialogStep>) = steps.map { it.command }
        assertEquals(listOf("review.resolveComment"), ids(resolveSteps(open, reply = null, edits = emptyMap())))
        assertEquals(listOf("review.resolveComment"), ids(resolveSteps(open, reply = "  ", edits = emptyMap())), "a blank reply is nothing typed")
        val steps = resolveSteps(open, reply = " Done ", edits = mapOf(1 to "Reply, edited", 2 to "another thread's"))
        assertEquals(listOf("review.editComment", "review.reply", "review.resolveComment"), ids(steps))
        assertEquals("Reply, edited", steps[0].params["text"]!!.jsonPrimitive.content)
        assertEquals("Done", steps[1].params["text"]!!.jsonPrimitive.content)
        assertEquals(0, steps[2].params["id"]!!.jsonPrimitive.int)
        assertEquals(true, steps[2].params["value"]!!.jsonPrimitive.boolean, "resolves outright, never toggles")
        // An edit that changed nothing is not a step.
        assertEquals(listOf("review.resolveComment"), ids(resolveSteps(open, reply = null, edits = mapOf(1 to "Reply"))))
    }

    /** Delete All Resolved Comments and Delete All Comments say how many went, or that there were none (#104). */
    @Test
    fun deletingManySaysHowManyWent() {
        val three = deletedSummary(Json.parseToJsonElement("""{"deleted":[1,2,3]}"""), resolvedOnly = true)
        assertTrue("3" in three, three)
        val none = deletedSummary(Json.parseToJsonElement("""{"deleted":[]}"""), resolvedOnly = true)
        assertTrue("0" !in none && none != three, none)
        assertTrue(none != deletedSummary(Json.parseToJsonElement("""{"deleted":[]}"""), resolvedOnly = false), "none resolved is not the same as no comments")
    }
}
