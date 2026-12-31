package com.frostagram.patches.display

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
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

        // Circles are drawn past that: drawCircle(style, radius, alpha, blend mode, colour, centre) makes
        // a paint of the colour and hands it to the canvas. The scope that draws for a whole screen
        // and the one for a part of it both have it.
        val circles = mutableListOf<Pair<String, String>>()
        classDefForEach { classDef ->
            if (AccessFlags.INTERFACE.isSet(classDef.accessFlags)) return@classDefForEach
            classDef.methods.filter { method ->
                !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                    method.params.run { size == 6 && first().startsWith("L") && drop(1) == listOf("F", "F", "I", "J", "J") }
            }.forEach { method ->
                val calls = method.implementation?.instructions?.mapNotNull {
                    methodRef((it as? ReferenceInstruction)?.reference)?.let { called -> it.opcode to called }
                }.orEmpty()
                val paints = calls.any { (opcode, called) ->
                    opcode == Opcode.INVOKE_STATIC_RANGE && called.returnType.startsWith("L") &&
                        called.parameterTypes.map(CharSequence::toString).takeLast(3) == listOf("F", "I", "J")
                }
                val draws = calls.any { (opcode, called) ->
                    opcode == Opcode.INVOKE_INTERFACE && called.parameterTypes.map(CharSequence::toString).drop(1) == listOf("F", "J")
                }
                if (paints && draws) circles += classDef.type to method.name
            }
        }
        if (circles.size != 2) throw PatchException("Expected two Compose scopes that draw circles, found ${circles.size}")
        for ((type, name) in circles) {
            mutableClassDefBy(type).methods.single {
                it.name == name && it.params.size == 6 && it.params.drop(1) == listOf("F", "F", "I", "J", "J")
            }.addInstructions(
                0,
                """
                    invoke-static/range { p5 .. p6 }, Lcom/frostagram/extension/Frost;->circleColor(J)J
                    move-result-wide p5
                """,
            )
        }
    }
}
