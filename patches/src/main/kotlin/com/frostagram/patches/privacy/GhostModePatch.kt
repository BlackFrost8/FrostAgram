package com.frostagram.patches.privacy

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val GHOST = "Lcom/frostagram/extension/Ghost;"

// Queues the "mark thread seen" mutation of a DM thread (after piko's
// ViewDmAnonymouslyPatch): the trace-key prefix is a stable literal. It marks the chat
// read on this phone and then has it sent, so it is left to run; Quiet chats listens here.
internal object DmSeenFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("mark_thread_seen-"),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

// Sends that mutation to Instagram: the one place that does. It is told what to send and
// whom to report the outcome to.
internal object DmSeenSenderFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("IGDirectItemSeenMutation", "xig_direct_item_seen"),
    custom = { method, _ -> !AccessFlags.STATIC.isSet(method.accessFlags) },
)

// The DM composer's text watcher (after piko's DisableTypingStatusPatch): its
// afterTextChanged sets the input type flags 0x800033 / 0x800013.
internal object ComposerAfterTextChangedFingerprint : Fingerprint(
    name = "afterTextChanged",
    custom = { method, _ ->
        val literals = method.implementation?.instructions
            ?.mapNotNull { (it as? NarrowLiteralInstruction)?.narrowLiteral }.orEmpty()
        8388659 in literals && 8388627 in literals
    },
)

@Suppress("unused")
val ghostModePatch = bytecodePatch(
    name = "Ghost mode",
    description = "Optionally hides DM read receipts and the typing indicator (story views are " +
        "handled at the network layer). All off by default.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        // Fails the build if the step before the sender is gone: without it nothing is known
        // about when a chat was read.
        DmSeenFingerprint.method
        DmSeenSenderFingerprint.method.apply {
            // What the outcome is reported to has a static method for "it went well", which
            // passes on that there was no error: (null, null).
            val types = parameterTypes.map(CharSequence::toString)
            val (at, done) = types.indices.firstNotNullOfOrNull { i ->
                val type = types[i]
                val methods = runCatching { classDefBy(type) }.getOrNull()?.methods?.toList().orEmpty()
                val report = methods.singleOrNull {
                    AccessFlags.ABSTRACT.isSet(it.accessFlags) && it.returnType == "V" && it.parameterTypes.size == 2
                } ?: return@firstNotNullOfOrNull null
                val error = report.parameterTypes[0].toString()
                methods.singleOrNull { method ->
                    val code = method.implementation?.instructions?.toList().orEmpty()
                    AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                        method.parameterTypes.map(CharSequence::toString) == listOf(type) &&
                        code.any { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == report.name } &&
                        code.none { ((it as? ReferenceInstruction)?.reference as? FieldReference)?.type == error }
                }?.let { i + 1 to "$type->${it.name}($type)V" }
            } ?: throw PatchException("DM seen reports to nobody who takes a success")
            if (implementation!!.registerCount <= types.size + 1) throw PatchException("DM seen has no free register")
            addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, $GHOST->hideDmSeen()Z
                    move-result v0
                    if-eqz v0, :instagram
                    invoke-static/range { p$at .. p$at }, $done
                    return-void
                """,
                ExternalLabel("instagram", getInstruction(0)),
            )
        }

        val watcher = mutableClassDefBy(ComposerAfterTextChangedFingerprint.classDef.type)
        watcher.methods.single { it.name == "onTextChanged" }.apply {
            // The text is recorded first; the first flag read followed by its branch
            // is where the typing state starts. Stop there.
            val index = instructions.indices.firstOrNull { i ->
                instructions[i].opcode == Opcode.IGET_BOOLEAN && i + 1 < instructions.size &&
                    instructions[i + 1].opcode == Opcode.IF_NEZ
            } ?: throw PatchException("Composer text watcher changed shape")
            val register = getInstruction<OneRegisterInstruction>(index).registerA
            addInstructionsWithLabels(
                index,
                """
                    invoke-static { }, $GHOST->hideTyping()Z
                    move-result v$register
                    if-eqz v$register, :instagram
                    return-void
                """,
                ExternalLabel("instagram", getInstruction(index)),
            )
        }
    }
}
