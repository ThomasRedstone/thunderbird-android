package com.fsck.k9.controller

import com.fsck.k9.controller.MessagingControllerCommands.PendingAppend
import com.fsck.k9.controller.MessagingControllerCommands.PendingCommand
import com.fsck.k9.controller.MessagingControllerCommands.PendingDelete
import com.fsck.k9.controller.MessagingControllerCommands.PendingEmptySpam
import com.fsck.k9.controller.MessagingControllerCommands.PendingEmptyTrash
import com.fsck.k9.controller.MessagingControllerCommands.PendingExpunge
import com.fsck.k9.controller.MessagingControllerCommands.PendingMarkAllAsRead
import com.fsck.k9.controller.MessagingControllerCommands.PendingMoveAndMarkAsRead
import com.fsck.k9.controller.MessagingControllerCommands.PendingMoveOrCopy
import com.fsck.k9.controller.MessagingControllerCommands.PendingReplace
import com.fsck.k9.controller.MessagingControllerCommands.PendingSetFlag
import net.thunderbird.core.common.mail.Flag
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Pins the serialized form of every pending command. Commands already queued in databases on Android devices are
 * stored in exactly this form, so these strings must never change.
 */
class PendingCommandGoldenJsonTest {
    private val serializer = PendingCommandSerializer.getInstance()

    @Before
    fun setUp() {
        localMessageUidPrefixProvider = { "K9LOCAL:" }
    }

    @Test
    fun `every command type serializes to its pinned JSON`() {
        for ((name, command, json) in golden()) {
            assertEquals(name, command.commandName)
            assertEquals("serialized form of $name", json, serializer.serialize(command))
        }
    }

    @Test
    fun `every pinned JSON deserializes to the original command`() {
        for ((name, command, json) in golden()) {
            val restored = serializer.unserialize(DATABASE_ID, name, json)
            assertEquals(name, DATABASE_ID, restored.databaseId)
            restored.databaseId = 0
            assertEquals("round trip of $name", json, serializer.serialize(restored))
        }
    }

    @Test
    fun `deserialized fields match`() {
        val moveOrCopy = serializer.unserialize(DATABASE_ID, "move_or_copy", MOVE_OR_COPY) as PendingMoveOrCopy
        assertEquals(42, moveOrCopy.srcFolderId)
        assertEquals(23, moveOrCopy.destFolderId)
        assertEquals(true, moveOrCopy.isCopy)
        assertEquals(mapOf("uid_1" to "uid_other_1"), moveOrCopy.newUidMap)

        val setFlag = serializer.unserialize(DATABASE_ID, "set_flag", SET_FLAG) as PendingSetFlag
        assertEquals(Flag.SEEN, setFlag.flag)
        assertEquals(true, setFlag.newState)
        assertEquals(listOf("uid_1", "uid_2"), setFlag.uids)

        val replace = serializer.unserialize(DATABASE_ID, "replace", REPLACE) as PendingReplace
        assertEquals(7, replace.uploadMessageId)
        assertEquals(8, replace.deleteMessageId)
    }

    private data class Golden(val name: String, val command: PendingCommand, val json: String)

    private fun golden() = listOf(
        Golden(
            "move_or_copy",
            PendingMoveOrCopy.create(42, 23, true, mapOf("uid_1" to "uid_other_1")),
            MOVE_OR_COPY,
        ),
        Golden(
            "move_and_mark_as_read",
            PendingMoveAndMarkAsRead.create(42, 23, mapOf("uid_1" to "uid_other_1")),
            """{"databaseId":0,"destFolderId":23,"newUidMap":{"uid_1":"uid_other_1"},"srcFolderId":42}""",
        ),
        Golden("empty_spam", PendingEmptySpam.create(), """{"databaseId":0}"""),
        Golden("empty_trash", PendingEmptyTrash.create(), """{"databaseId":0}"""),
        Golden("set_flag", PendingSetFlag.create(42, true, Flag.SEEN, listOf("uid_1", "uid_2")), SET_FLAG),
        Golden("append", PendingAppend.create(42, "uid_1"), """{"databaseId":0,"folderId":42,"uid":"uid_1"}"""),
        Golden("replace", PendingReplace.create(42, 7, 8), REPLACE),
        Golden("mark_all_as_read", PendingMarkAllAsRead.create(42), """{"databaseId":0,"folderId":42}"""),
        Golden(
            "delete",
            PendingDelete.create(42, listOf("uid_1", "uid_2")),
            """{"databaseId":0,"folderId":42,"uids":["uid_1","uid_2"]}""",
        ),
        Golden("expunge", PendingExpunge.create(42), """{"databaseId":0,"folderId":42}"""),
    )

    private companion object {
        const val DATABASE_ID = 123L
        const val MOVE_OR_COPY =
            """{"databaseId":0,"destFolderId":23,"isCopy":true,"newUidMap":{"uid_1":"uid_other_1"},"srcFolderId":42}"""
        const val SET_FLAG =
            """{"databaseId":0,"flag":"SEEN","folderId":42,"newState":true,"uids":["uid_1","uid_2"]}"""
        const val REPLACE = """{"databaseId":0,"deleteMessageId":8,"folderId":42,"uploadMessageId":7}"""
    }
}
