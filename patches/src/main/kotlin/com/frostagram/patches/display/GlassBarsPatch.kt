package com.frostagram.patches.display

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.frostagram.patches.quoicouview.methodRef
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val GLASS = "Lcom/frostagram/extension/Glass;"
private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"
private const val INSET = "Landroid/graphics/drawable/InsetDrawable;"
private const val CANVAS = "Landroid/graphics/Canvas;"

/** The tag Instagram gives the search bar of the inbox. */
private const val SEARCH_TAG = "search_row"

@Suppress("unused")
val glassBarsPatch = bytecodePatch(
    name = "Glass bars",
    description = "Lets the bottom bar and the search bar of the Messages page be see-through, " +
        "so that they do not cut the page off.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        // --- The pill behind the bottom bar ----------------------------------------------------

        // A drawing made from a colour, a shadow's two sizes and its colour. There are a few of
        // those; the bar's is put in an inset, for an activity's view.
        val pills = mutableSetOf<String>()
        classDefForEach { classDef ->
            if (classDef.superclass == DRAWABLE &&
                classDef.methods.any { it.name == "<init>" && it.params == listOf("I", "F", "F", "I") }
            ) pills += classDef.type
        }
        val used = mutableSetOf<String>()
        classDefForEach { classDef ->
            classDef.methods.forEach methods@{ method ->
                if (!AccessFlags.STATIC.isSet(method.accessFlags) ||
                    method.params.take(2) != listOf("Landroid/app/Activity;", "Landroid/view/View;")
                ) return@methods
                val made = method.implementation?.instructions?.filter { it.opcode == Opcode.NEW_INSTANCE }
                    ?.map { (it as ReferenceInstruction).reference.toString() } ?: return@methods
                if (INSET in made) used += made.filter { it in pills }
            }
        }
        val pill = mutableClassDefBy(
            used.singleOrNull() ?: throw PatchException("Expected one bottom bar drawing, found ${used.size}"),
        )
        // The shadow's colour never changes, the bar's does.
        val color = pill.fields.singleOrNull {
            it.type == "I" && !AccessFlags.FINAL.isSet(it.accessFlags) && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: throw PatchException("The bottom bar drawing has no single colour")
        pill.methods.single { it.name == "draw" && it.params == listOf(CANVAS) }.apply {
            addInstructionsWithLabels(
                0,
                """
                    iget v0, p0, ${pill.type}->${color.name}:I
                    invoke-static { p0, p1, v0 }, $GLASS->drawBar($DRAWABLE${CANVAS}I)Z
                    move-result v0
                    if-eqz v0, :own
                    return-void
                """,
                ExternalLabel("own", instructions[0]),
            )
        }

        // --- The search bar --------------------------------------------------------------------

        // Drawn by the same class as the row it is in, as a rounded background:
        // background(modifier, radius, colour).
        val rows = mutableSetOf<String>()
        classDefForEach { classDef ->
            if (classDef.methods.any { method ->
                    method.implementation?.instructions?.any {
                        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == SEARCH_TAG
                    } == true
                }
            ) rows += classDef.type
        }
        var painted = 0
        rows.forEach { type ->
            val fields = classDefBy(type).methods.filter { it.paintsField() }
            fields.forEach { field ->
                mutableClassDefBy(type).methods.single {
                    it.name == field.name && it.params == field.params && it.returnType == field.returnType
                }.apply {
                    instructions.filter { it.isField() }.reversed().forEach { paint ->
                        val value = (paint as FiveRegisterInstruction).registerE
                        addInstructions(
                            paint.location.index,
                            """
                                invoke-static { v$value, v${value + 1} }, $GLASS->fieldColor(J)J
                                move-result-wide v$value
                            """,
                        )
                        painted++
                    }
                }
            }
        }
        if (painted == 0) throw PatchException("The inbox search bar paints no rounded background")
    }
}

private fun Any.isField(): Boolean {
    val instruction = this as? ReferenceInstruction ?: return false
    val called = methodRef(instruction.reference) ?: return false
    return instruction.opcode == Opcode.INVOKE_STATIC && called.parameterTypes.size == 3 &&
        called.parameterTypes[1].toString() == "F" && called.parameterTypes[2].toString() == "J" &&
        called.parameterTypes[0].toString() == called.returnType
}

private fun Method.paintsField() = implementation?.instructions?.any { it.isField() } == true
