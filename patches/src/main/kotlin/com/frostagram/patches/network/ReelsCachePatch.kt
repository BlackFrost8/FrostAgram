package com.frostagram.patches.network

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val BLOCK_CLASS = "Lcom/frostagram/extension/Block;"

// "ClipsDiscoverNetworkCache", by its own log tag, as it reads what it stored.
private object ReelsCacheReadFingerprint : Fingerprint(
    parameters = listOf("Z"),
    strings = listOf("ClipsDiscoverNetworkCache", "available_count"),
)

/**
 * Instagram keeps the last reels it was sent for the Reels tab as text in the account's
 * preferences, next to settings that must stay, so clearing the caches leaves them. With
 * Reels blocked the tab would go on playing those. The text is read in one place.
 */
@Suppress("unused")
val reelsCachePatch = bytecodePatch(
    name = "Stored reels",
    description = "Keeps the Reels tab from showing the reels Instagram stored earlier while " +
        "Reels are blocked.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        ReelsCacheReadFingerprint.method.apply {
            val stored = instructions.firstOrNull {
                it.opcode == Opcode.CHECK_CAST &&
                    (it as ReferenceInstruction).reference.toString() == "Ljava/lang/String;"
            } ?: throw PatchException("The reels cache no longer reads a text")
            val register = (stored as OneRegisterInstruction).registerA
            addInstructions(
                stored.location.index + 1,
                "invoke-static/range { v$register .. v$register }, " +
                    "$BLOCK_CLASS->storedReels(Ljava/lang/String;)Ljava/lang/String;\n" +
                    "move-result-object v$register",
            )
        }
    }
}
