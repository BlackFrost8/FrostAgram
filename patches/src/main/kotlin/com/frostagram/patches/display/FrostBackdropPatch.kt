package com.frostagram.patches.display

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.frostagram.patches.quoicouview.methodRef
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

/** The tag Instagram gives a chat of the inbox, which paints a background right after it. */
private const val ROW_TAG = "row_inbox_container"
/** How far after its tag a row paints its background, in instructions. */
private const val REACH = 40

@Suppress("unused")
val frostBackdropPatch = bytecodePatch(
    name = "Frost backdrop",
    description = "Keeps Instagram's newer screens from painting the page's colour over the frost " +
        "FrostAgram lays behind every page.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        // Compose screens paint a background with one function: background(modifier, shape,
        // colour). A chat of the inbox shows which one that is in this version.
        val backgrounds = mutableSetOf<MethodReference>()
        classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                val body = method.implementation?.instructions?.toList() ?: return@forEach
                val tag = body.indexOfFirst {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == ROW_TAG
                }
                if (tag < 0) return@forEach
                body.drop(tag).take(REACH).firstNotNullOfOrNull {
                    methodRef((it as? ReferenceInstruction)?.reference)?.takeIf { called ->
                        it.opcode == Opcode.INVOKE_STATIC && called.parameterTypes.size == 3 &&
                            called.parameterTypes[2].toString() == "J" &&
                            called.parameterTypes[0].toString() == called.returnType
                    }
                }?.let { backgrounds += it }
            }
        }
        val background = backgrounds.distinctBy { it.toString() }.singleOrNull()
            ?: throw PatchException("Expected one Compose background, found ${backgrounds.size}")
        mutableClassDefBy(background.definingClass).methods.single {
            it.name == background.name && it.params == background.parameterTypes.map(CharSequence::toString)
        }.addInstructions(
            0,
            """
                invoke-static { p2, p3 }, Lcom/frostagram/extension/Frost;->pageColor(J)J
                move-result-wide p2
            """,
        )
    }
}
