package com.frostagram.patches.network

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.frostagram.patches.quoicouview.methodRef
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val BLOCK_CLASS = "Lcom/frostagram/extension/Block;"
private const val LIST = "Ljava/util/List;"
private const val STRING = "Ljava/lang/String;"

// Gets the people the inbox recommends under its chats, or takes those it got before the
// page was opened. Both of its log events are kept as plain names.
private object InboxPeopleFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Z"),
    strings = listOf("recommended_users_prefetched", "recommended_users_fetch_start"),
)

/**
 * With few chats listed, which is what Quiet chats makes of the inbox, Instagram fills the
 * page with people: "Accounts to follow back" ({@code people_who_follow_you}) and others to
 * follow. They come by GraphQL, together with everything else of that kind, so there is no
 * address to filter.
 *
 * The answer is handed to the inbox's list by two methods, one for each place it can show
 * them in. Both take null for "nobody to recommend", and Block.filterInboxPeople turns the
 * answer into that.
 */
@Suppress("unused")
val inboxSuggestionsPatch = bytecodePatch(
    name = "Suggested accounts in Messages",
    description = "Drops the accounts to follow (back) that Instagram lists under the chats, gated on " +
        "the Suggested accounts toggle.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        val calls = InboxPeopleFingerprint.method.instructions
            .mapNotNull { methodRef((it as? ReferenceInstruction)?.reference) }
            .filter { it.returnType == "V" }
            .distinctBy { it.toString() }
        fun taking(vararg types: String) = calls.filter { call ->
            call.parameterTypes.map { it.toString() } == types.toList()
        }
        val named = taking(LIST, STRING).singleOrNull()
            ?: throw PatchException("The inbox has no single place for people with a name")
        val plain = taking(LIST).singleOrNull { it.definingClass == named.definingClass }
            ?: throw PatchException("The inbox has no single second place for people")

        for (place in listOf(named, plain)) {
            mutableClassDefBy(place.definingClass).methods.single {
                it.name == place.name && it.returnType == "V" &&
                    it.params == place.parameterTypes.map { type -> type.toString() }
            }.addInstructions(
                0,
                """
                    invoke-static/range { p1 .. p1 }, $BLOCK_CLASS->filterInboxPeople($LIST)$LIST
                    move-result-object p1
                """,
            )
        }
    }
}
