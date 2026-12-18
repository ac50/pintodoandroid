package io.github.ac50.pintodo.core

import org.json.JSONObject
import org.junit.Test

class EditSpecTest {
    /** The record's own values with the keys the case gives laid over them: a key the case leaves out
     *  is equal on both sides, so it is never committed. */
    private fun values(given: JSONObject?, todo: Todo): EditorValues {
        var values = EditorValues(todo)
        if (given == null) return values
        if (given.has("title")) values = values.copy(title = given.getString("title"))
        if (given.has("remindAt")) values = values.copy(remindAt = specTime(given.opt("remindAt")))
        if (given.has("dueAt")) values = values.copy(dueAt = specTime(given.opt("dueAt")))
        if (given.has("urgency")) values = values.copy(urgency = given.getInt("urgency"))
        if (given.has("importance")) values = values.copy(importance = given.getInt("importance"))
        return values
    }

    @Test fun editsJson() = runCases("edits.json") { c ->
        val before = specBoard(c)
        val op = c.obj("op")
        val id = specId(op.getString("id"))
        val after = when (val type = op.getString("type")) {
            "add" -> before.add(id, op.getString("title"), c.now, c.zone)
            "rename" -> before.rename(id, op.getString("title"), c.now)
            "commit" -> {
                val todo = before.todo(id) ?: throw AssertionError("no todo $id")
                before.commit(id, values(op.optJSONObject("opened"), todo), values(op.optJSONObject("left"), todo), c.now)
            }
            "setDaily" -> before.setDaily(id, op.getBoolean("value"), c.now, c.zone)
            "delete" -> before.delete(id, c.now)
            "moveBefore" -> before.moveBefore(id, specId(op.getString("target")), c.now, c.zone)
            "moveAfter" -> before.moveAfter(id, specId(op.getString("target")), c.now, c.zone)
            else -> throw AssertionError("unknown op $type")
        }
        assertChanged(c, before, after)
    }
}
