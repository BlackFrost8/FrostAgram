package com.frostagram.patches.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.frostagram.patches.privacy.DmSeenFingerprint
import com.frostagram.patches.privacy.ghostModePatch
import com.frostagram.patches.quoicouview.addBridge
import com.frostagram.patches.quoicouview.methodRef
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val QUIET = "Lcom/frostagram/extension/QuietChats;"
private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val THREAD_KEY = "Lcom/instagram/model/direct/DirectThreadKey;"
private const val SHARE_TARGET = "Lcom/instagram/model/direct/DirectShareTarget;"
private const val RECIPIENT = "Lcom/instagram/pendingmedia/model/recipients/PendingRecipient;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

// Builds the row of one inbox chat from its thread. It counts how often the inbox was
// entered under this preference key; the other users of the key return no object.
private object InboxRowFactoryFingerprint : Fingerprint(
    strings = listOf("inbox_entrypoint_count"),
    custom = { method, _ ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType.startsWith("L") &&
            method.parameterTypes.size > 3
    },
)

// Puts the whole inbox list together and publishes it, for both the view inbox and the
// Compose one. The trace section name survives.
private object InboxListBuildFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("InboxViewModelGenerator.calculateAndApplyDiffUpdate"),
)

/** An interface and every interface it extends. */
private fun BytecodePatchContext.interfaceTree(type: String): Set<String> {
    val seen = linkedSetOf<String>()
    fun visit(name: String) {
        if (!seen.add(name)) return
        runCatching { classDefBy(name) }.getOrNull()?.interfaces?.forEach { visit(it) }
    }
    visit(type)
    return seen
}

private fun Any.fieldRef() = (this as? ReferenceInstruction)?.reference as? FieldReference

@Suppress("unused")
val quietChatsPatch = bytecodePatch(
    name = "Quiet chats",
    description = "Lets chosen people stay off the Messages tab until they send something new, " +
        "without blocking them. Nobody is chosen by default.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    // Both hook the start of "mark as read". Ghost mode returns from there, so this
    // patch has to be applied after it to come first in the method.
    dependsOn(ghostModePatch)

    execute {
        // --- What a chat's row is built from ------------------------------------------

        val factory = InboxRowFactoryFingerprint.method
        val factoryClass = InboxRowFactoryFingerprint.classDef
        val rowType = factory.returnType
        val sessionField = factoryClass.fields.singleOrNull { it.type == SESSION }
            ?: throw PatchException("Inbox row factory has no single user session")

        fun threadMethod(tree: Set<String>, what: String, match: (Method) -> Boolean) = tree.firstNotNullOfOrNull {
            runCatching { classDefBy(it) }.getOrNull()?.methods?.firstOrNull(match)
        } ?: throw PatchException("Inbox thread has no $what")

        val threadIndex = factory.params.indices.singleOrNull { i ->
            interfaceTree(factory.params[i]).any { type ->
                runCatching { classDefBy(type) }.getOrNull()?.methods?.any {
                    AccessFlags.ABSTRACT.isSet(it.accessFlags) && it.returnType == THREAD_KEY && it.params.isEmpty()
                } == true
            }
        } ?: throw PatchException("Inbox row factory takes no single thread")
        val thread = interfaceTree(factory.params[threadIndex])
        val isUnread = threadMethod(thread, "unread check") {
            it.returnType == "Z" && it.params == listOf(SESSION)
        }
        val getKey = threadMethod(thread, "key") { it.returnType == THREAD_KEY && it.params.isEmpty() }
        // The unread check's own interface has one time in it: the last activity's.
        val activity = classDefBy(isUnread.definingClass).methods.singleOrNull {
            it.returnType == "J" && it.params.isEmpty()
        } ?: throw PatchException("Inbox thread has no single activity time")

        // The only text the row takes from the thread itself is the chat's title: a group's
        // name, or a nickname.
        val title = factory.instructions.mapNotNull { methodRef((it as? ReferenceInstruction)?.reference) }
            .filter { it.definingClass in thread && it.returnType == STRING && it.parameterTypes.isEmpty() }
            .distinctBy { it.name }.singleOrNull()
            ?: throw PatchException("Inbox row takes no single title from its thread")

        // Six locals are borrowed before the method has written any of its own.
        val wide = factory.params.take(threadIndex).count { it == "J" || it == "D" }
        val inputs = 1 + factory.params.sumOf { (if (it == "J" || it == "D") 2 else 1).toInt() }
        if (factory.implementation!!.registerCount - inputs < 6) {
            throw PatchException("Inbox row factory has no free registers")
        }
        factory.addInstructions(
            0,
            """
                move-object/from16 v0, p0
                iget-object v0, v0, ${factoryClass.type}->${sessionField.name}:$SESSION
                invoke-static { v0 }, $QUIET->onSession($OBJECT)V
                move-object/from16 v1, p${1 + threadIndex + wide}
                invoke-interface { v1, v0 }, ${isUnread.definingClass}->${isUnread.name}($SESSION)Z
                move-result v2
                invoke-interface { v1 }, ${getKey.definingClass}->${getKey.name}()$THREAD_KEY
                move-result-object v3
                invoke-interface { v1 }, ${activity.definingClass}->${activity.name}()J
                move-result-wide v4
                invoke-interface { v1 }, ${title.definingClass}->${title.name}()$STRING
                move-result-object v1
                invoke-static { v3, v2, v4, v5, v1 }, $QUIET->onThread(${OBJECT}ZJ$STRING)V
            """,
        )

        // --- The finished list -------------------------------------------------------------

        val build = InboxListBuildFingerprint.method
        if (!AccessFlags.STATIC.isSet(build.accessFlags) || build.params.size != 1) {
            throw PatchException("Inbox list build is no longer a static method on the generator")
        }
        val generatorType = build.params.single()
        val code = build.instructions.toList()

        // "Is there no search going on": state.search instanceof Idle.
        val idleAt = code.indices.filter { i ->
            if (i == 0 || code[i].opcode != Opcode.INSTANCE_OF || code[i - 1].opcode != Opcode.IGET_OBJECT) {
                return@filter false
            }
            val idle = ((code[i] as ReferenceInstruction).reference as TypeReference).type
            runCatching { classDefBy(idle) }.getOrNull()?.superclass == code[i - 1].fieldRef()?.type
        }.singleOrNull() ?: throw PatchException("Inbox list build no longer checks for a search")
        val searchField = code[idleAt - 1].fieldRef()!!
        val idleType = ((code[idleAt] as ReferenceInstruction).reference as TypeReference).type
        val stateRegister = (code[idleAt - 1] as TwoRegisterInstruction).registerB

        val publishAt = (idleAt until code.size).firstOrNull { i ->
            code[i].opcode == Opcode.INVOKE_VIRTUAL &&
                methodRef((code[i] as ReferenceInstruction).reference)?.let {
                    it.returnType == "V" && it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT)
                } == true
        } ?: throw PatchException("Inbox list build no longer publishes its list")
        val publish = methodRef((code[publishAt] as ReferenceInstruction).reference)!!
        val subjectRegister = (code[publishAt] as FiveRegisterInstruction).registerC
        val updateRegister = (code[publishAt] as FiveRegisterInstruction).registerD
        val updateType = code.take(publishAt).lastOrNull {
            it.opcode == Opcode.NEW_INSTANCE && (it as OneRegisterInstruction).registerA == updateRegister
        }?.let { ((it as ReferenceInstruction).reference as TypeReference).type }
            ?: throw PatchException("Inbox list is not built where it is published")
        if (classDefBy(updateType).fields.count { it.type == LIST && !AccessFlags.STATIC.isSet(it.accessFlags) } != 1) {
            throw PatchException("Inbox list update holds no single list")
        }

        // Earlier steps jump straight to the publishing call, so the hook takes that
        // instruction's place, and the call follows it.
        build.replaceInstruction(
            publishAt,
            "invoke-static { v$updateRegister, v$stateRegister }, $QUIET->onInboxList($OBJECT$OBJECT)V",
        )
        build.addInstructions(
            publishAt + 1,
            "invoke-virtual { v$subjectRegister, v$updateRegister }, " +
                "${publish.definingClass}->${publish.name}($OBJECT)V",
        )
        build.addInstructions(0, "invoke-static/range { p0 .. p0 }, $QUIET->onInboxBuild($OBJECT)V")

        // --- Marking as read ------------------------------------------------------------------

        val seen = DmSeenFingerprint.method
        val threadIdIndex = seen.params.indexOf(STRING)
        if (threadIdIndex < 0) throw PatchException("DM seen takes no thread id")
        seen.addInstructions(
            0,
            "invoke-static/range { p$threadIdIndex .. p$threadIdIndex }, $QUIET->onSeen($STRING)V",
        )

        // --- Reading rows, keys and names --------------------------------------------------------

        val row = classDefBy(rowType)
        fun rowField(type: String) = row.fields.singleOrNull { it.type == type }?.name
            ?: throw PatchException("Inbox row has no single $type")
        val rowKey = rowField(THREAD_KEY)
        val rowTarget = rowField(SHARE_TARGET)

        val keyClass = classDefBy(THREAD_KEY)
        val keyInit = keyClass.methods.singleOrNull {
            it.name == "<init>" && it.params == listOf(STRING, STRING, LIST)
        } ?: throw PatchException("Thread key has no (id, id, people) constructor")
        val firstArgument = keyInit.implementation!!.registerCount - 3
        val keyThread = keyInit.implementation!!.instructions.firstNotNullOfOrNull {
            it.fieldRef()?.takeIf { ref ->
                it.opcode == Opcode.IPUT_OBJECT && ref.type == STRING &&
                    (it as TwoRegisterInstruction).registerA == firstArgument
            }
        }?.name ?: throw PatchException("Thread key does not keep its thread id")
        val keyPeople = keyClass.fields.singleOrNull {
            it.type == LIST && !AccessFlags.STATIC.isSet(it.accessFlags)
        }?.name ?: throw PatchException("Thread key has no single list of people")

        // The recipient's display name is its full name, or its username when that is empty.
        val names = classDefBy(RECIPIENT).methods.firstNotNullOfOrNull { method ->
            val body = method.implementation?.instructions?.toList().orEmpty()
            val measuresName = body.any {
                methodRef((it as? ReferenceInstruction)?.reference)?.let { ref ->
                    ref.definingClass == STRING && ref.name == "length"
                } == true
            }
            val read = body.mapNotNull { it.fieldRef() }.filter { it.type == STRING }.map { it.name }.distinct()
            read.takeIf {
                method.returnType == STRING && method.params.isEmpty() && measuresName && it.size == 2
            }
        } ?: throw PatchException("Recipient has no display name")

        mutableClassDefBy(QUIET).apply {
            fun fill(name: String, parameter: String, returns: String, smali: String) {
                val stub = methods.singleOrNull {
                    it.name == name && it.params == listOf(parameter) && it.returnType == returns
                } ?: throw PatchException("Extension has no $name stub")
                methods.remove(stub)
                addBridge(name, listOf(parameter), returns, registers = 2, smali, stub.accessFlags)
            }

            fun read(name: String, owner: String, field: String, type: String, returns: String) = fill(
                name, OBJECT, returns,
                """
                    instance-of v0, p0, $owner
                    if-nez v0, :known
                    const/4 v0, 0x0
                    return-object v0
                    :known
                    check-cast p0, $owner
                    iget-object v0, p0, $owner->$field:$type
                    return-object v0
                """,
            )

            read("threadKey", rowType, rowKey, THREAD_KEY, OBJECT)
            read("shareTarget", rowType, rowTarget, SHARE_TARGET, OBJECT)
            read("threadId", THREAD_KEY, keyThread, STRING, STRING)
            read("recipientIds", THREAD_KEY, keyPeople, LIST, LIST)
            read("fullName", RECIPIENT, names[0], STRING, STRING)
            read("username", RECIPIENT, names[1], STRING, STRING)
            fill(
                "isSearching", OBJECT, "Z",
                """
                    check-cast p0, ${searchField.definingClass}
                    iget-object v0, p0, ${searchField.definingClass}->${searchField.name}:${searchField.type}
                    instance-of v0, v0, $idleType
                    xor-int/lit8 v0, v0, 0x1
                    return v0
                """,
            )
            fill(
                "rebuild", OBJECT, "V",
                """
                    check-cast p0, $generatorType
                    invoke-static { p0 }, ${build.definingClass}->${build.name}($generatorType)V
                    return-void
                """,
            )
        }
    }
}
