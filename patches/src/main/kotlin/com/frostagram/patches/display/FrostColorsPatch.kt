package com.frostagram.patches.display

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderArrayPayload
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction51l
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val FROST = "Lcom/frostagram/extension/FrostColors;"
private const val SPINNER = "Lcom/instagram/ui/widget/gradientspinner/GradientSpinner;"
private const val THEME = "Lcom/instagram/compose/core/theme/"

/** The colours of Instagram's Compose screens, in the order they build on each other. */
private val BASES = listOf("${THEME}BaseColors;", "${THEME}BasePrismColors;", "${THEME}BasePrismColorsV2;")

/** The key of a ring's colours in the server's answer: "colors". */
private val COLORS_KEY = "colors".hashCode().toLong()

/** Steps of the brand gradient, today's and older ones, as Instagram writes them in code. */
private val BRAND_STEPS = setOf(
    0xFFD600, 0xFF7A00, 0xFE1D37, 0xFF0169, 0xFF0069, 0xD300C5, 0x7638FA, 0xF77737, 0xFFDC80, 0x833AB4, 0xE1306C,
)

private val Instruction.method get() = (this as? ReferenceInstruction)?.reference as? MethodReference
private val Instruction.field get() = (this as? ReferenceInstruction)?.reference as? FieldReference

private fun Instruction.isParseColor() = opcode == Opcode.INVOKE_STATIC &&
    method?.let { it.definingClass == "Landroid/graphics/Color;" && it.name == "parseColor" } == true

/** The colour a constant stands for, if it is a solid one. */
private fun solid(value: Long): Int? =
    if (value in Int.MIN_VALUE.toLong()..0xFFFFFFFFL && value.toInt() ushr 24 == 0xFF) value.toInt() else null

private val Instruction.color: Int?
    get() = if (this is OneRegisterInstruction && this is WideLiteralInstruction && opcode.name.startsWith("const")) {
        solid(wideLiteral)
    } else {
        null
    }

// Reads a colour of a page laid out by the server, written as text.
private object ServerColorFingerprint : Fingerprint(
    returnType = "I",
    parameters = listOf("Ljava/lang/String;"),
    strings = listOf("can't parse color value: "),
)

@Suppress("unused")
val frostColorsPatch = bytecodePatch(
    name = "FrostAgram colours",
    description = "Replaces Instagram's yellow, red and purple gradient with cyan, close friends' green " +
        "with dark blue, and the blue of links, buttons and badges with cyan.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    dependsOn(frostResourcesPatch)

    extendWith(EXTENSION)

    execute {
        // --- Pages laid out by the server ------------------------------------------------------------

        ServerColorFingerprint.method.apply {
            val returns = instructions.filter { it.opcode == Opcode.RETURN }.map { it.location.index }
            if (returns.isEmpty()) throw PatchException("A page's colour is no longer returned")
            returns.reversed().forEach { at ->
                val color = (instructions[at] as OneRegisterInstruction).registerA
                // In its place, not before it: a jump to it has to come by here as well.
                replaceInstruction(at, "invoke-static { v$color }, $FROST->screenColor(I)I")
                addInstructions(
                    at + 1,
                    """
                        move-result v$color
                        return v$color
                    """,
                )
            }
        }

        // --- Story rings ---------------------------------------------------------------------------

        // The server describes a ring by its colours, as text. They are read in one place for
        // views and in one or two for Compose, each with Color.parseColor.
        val spinner = classDefBy(SPINNER)
        val setColors = spinner.methods.singleOrNull { it.name == "setGradientRingSpecColors" }
            ?: throw PatchException("Story ring no longer takes a description")
        val ringType = setColors.params.single()
        val listReader = setColors.implementation!!.instructions.mapNotNull { it.method }.firstOrNull {
            it.returnType == "[I" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/util/List;")
        } ?: throw PatchException("Story ring no longer reads its colours from a list")

        fun Method.readsRing() = implementation?.instructions?.let { code ->
            (definingClass == listReader.definingClass && name == listReader.name && returnType == "[I") ||
                code.any { it is WideLiteralInstruction && it.wideLiteral == COLORS_KEY } &&
                (ringType in params || code.any { it.field?.type == ringType })
        } == true

        var viewReaders = 0
        var composeReaders = 0

        // --- Gradients written into the code ----------------------------------------------------------

        fun ArrayPayload.colors() =
            if (elementWidth == 4 && arrayElements.size in 3..20) arrayElements.map { solid(it.toLong()) } else emptyList()

        fun ArrayPayload.isBrandGradient() = colors().let { colors ->
            colors.isNotEmpty() && colors.all { it != null && FrostPalette.brand(it) != null } &&
                colors.any { FrostPalette.isPink(it!!) } && colors.any { FrostPalette.isWarm(it!!) }
        }

        // A few steps of the gradient and hardly any other colour. A long list of colours is a
        // palette to pick from, not a gradient.
        fun Method.isBrandGradient(): Boolean {
            val colors = implementation?.instructions?.mapNotNull { it.color }.orEmpty().toSet()
            return colors.count { it and 0xFFFFFF in BRAND_STEPS } >= 3 && colors.count { FrostPalette.brand(it) != null } <= 8
        }

        var gradients = 0
        classDefForEach classes@{ cls ->
            if (cls.type.startsWith(THEME) || cls.type.startsWith("Lcom/frostagram/")) return@classes
            // The styles of the story text tool: they end up in what you post.
            val isTextTool = cls.fields.any { it.type == "Landroid/text/Layout\$Alignment;" }
            val rings = cls.methods.filter { method ->
                method.implementation?.instructions?.any { it.isParseColor() } == true && method.readsRing()
            }
            val drawn = if (isTextTool) emptyList() else cls.methods.filter { method ->
                method.implementation?.instructions?.any { it is ArrayPayload && it.isBrandGradient() } == true ||
                    method.isBrandGradient()
            }
            if (rings.isEmpty() && drawn.isEmpty()) return@classes

            for (method in mutableClassDefBy(cls.type).methods) {
                fun Method.isIn(list: List<Method>) = list.any {
                    it.name == name && it.params == params && it.returnType == returnType
                }
                if (method.isIn(rings)) {
                    method.instructions.toList().forEachIndexed { index, instruction ->
                        if (!instruction.isParseColor()) return@forEachIndexed
                        val color = (instruction as FiveRegisterInstruction).registerC
                        method.replaceInstruction(index, "invoke-static { v$color }, $FROST->ringColor(Ljava/lang/String;)I")
                    }
                    if (method.returnType == "[I") viewReaders++ else composeReaders++
                }
                if (method.isIn(drawn)) {
                    val single = method.isBrandGradient()
                    method.instructions.toList().forEachIndexed { index, instruction ->
                        val code = method.implementation!!
                        if (instruction is ArrayPayload && instruction.isBrandGradient()) {
                            code.replaceInstruction(
                                index,
                                BuilderArrayPayload(4, instruction.colors().map { FrostPalette.brand(it!!)!! as Number }),
                            )
                        } else if (single) {
                            val color = instruction.color?.let { FrostPalette.brand(it) } ?: return@forEachIndexed
                            val register = (instruction as OneRegisterInstruction).registerA
                            code.replaceInstruction(
                                index,
                                if (instruction.opcode.setsWideRegister()) {
                                    BuilderInstruction51l(Opcode.CONST_WIDE, register, color.toLong() and 0xFFFFFFFFL)
                                } else {
                                    BuilderInstruction31i(Opcode.CONST, register, color)
                                },
                            )
                        }
                    }
                    gradients++
                }
            }
        }
        if (viewReaders != 1 || composeReaders == 0) {
            throw PatchException("Story ring colours are read in $viewReaders and $composeReaders places")
        }
        if (gradients == 0) throw PatchException("Instagram has no gradients in code")

        // --- Compose theme --------------------------------------------------------------------------------

        // Compose keeps a colour as a long with the colour in the upper half. The bases hold
        // the plain colours; the light and dark themes pick from them in their initialisers.
        val values = mutableMapOf<String, Long>()
        for (base in BASES) {
            val held = mutableMapOf<Int, Long>()
            val initialiser = classDefBy(base).methods.single { it.name == "<clinit>" }
            for (instruction in initialiser.implementation!!.instructions) {
                val register = (instruction as? OneRegisterInstruction)?.registerA ?: continue
                val opcode = instruction.opcode
                when {
                    opcode == Opcode.SPUT_WIDE -> held[register]?.let { values[instruction.field.toString()] = it }
                    opcode == Opcode.SGET_WIDE ->
                        values[instruction.field.toString()]?.let { held[register] = it } ?: held.remove(register)
                    opcode == Opcode.SHL_LONG_2ADDR -> held[register]?.let { held[register] = it shl 32 }
                    opcode.setsWideRegister() ->
                        (instruction as? WideLiteralInstruction)?.let { held[register] = it.wideLiteral } ?: held.remove(register)
                }
            }
        }

        fun FieldReference.isBase() = definingClass in BASES
        fun FieldReference.isBrand() = name.startsWith("PINK_") || name.startsWith("PURPLE_") ||
            name.startsWith("LAVENDER_") || name.startsWith("ORANGE_") || name.startsWith("YELLOW_")
        fun FieldReference.isBlue() = name.startsWith("BLUE_") || name.startsWith("INDIGO_")
        fun FieldReference.color() = values[toString()]?.let { (it ushr 32).toInt() }
        fun packed(color: Int) = color.toLong() shl 32

        var themes = 0
        var replaced = 0
        var screens = 0
        classDefForEach classes@{ cls ->
            if (cls.type in BASES) return@classes
            val isTheme = cls.methods.any { method ->
                method.name == "<clinit>" && AccessFlags.STATIC.isSet(method.accessFlags) &&
                    (method.implementation?.instructions?.count { it.opcode == Opcode.SGET_WIDE && it.field!!.isBase() } ?: 0) >= 20
            }
            if (!isTheme) {
                // Single screens that pick the main buttons' indigo themselves. A method that picks
                // many shades is a table of colours, and Threads' cards are not Instagram's look.
                fun Method.indigo() = implementation?.instructions?.filter {
                    it.opcode == Opcode.SGET_WIDE && it.field!!.run { isBase() && name.startsWith("INDIGO_") }
                }.orEmpty()
                if (cls.methods.none { it.indigo().size in 1..8 }) return@classes
                for (method in mutableClassDefBy(cls.type).methods) {
                    if (method.indigo().size !in 1..8 || method.params.any { "/barcelona/" in it }) continue
                    method.instructions.toList().forEachIndexed { index, instruction ->
                        val field = instruction.field ?: return@forEachIndexed
                        if (instruction.opcode != Opcode.SGET_WIDE || !field.isBase() || !field.name.startsWith("INDIGO_")) {
                            return@forEachIndexed
                        }
                        val color = field.color()?.let { FrostPalette.accent(it) } ?: return@forEachIndexed
                        val register = (instruction as OneRegisterInstruction).registerA
                        method.implementation!!.replaceInstruction(
                            index,
                            BuilderInstruction51l(Opcode.CONST_WIDE, register, packed(color)),
                        )
                        screens++
                    }
                }
                return@classes
            }
            themes++
            val method = mutableClassDefBy(cls.type).methods.single { it.name == "<clinit>" }
            val code = method.implementation!!
            // The theme's red is copied into the gradient next to orange, where it alone changes:
            // elsewhere it stands for likes and for deleting.
            val reds = mutableMapOf<Int, Int>()
            var gradientRed = -1
            method.instructions.toList().forEachIndexed { index, instruction ->
                val register = (instruction as? OneRegisterInstruction)?.registerA ?: return@forEachIndexed
                val field = instruction.field?.takeIf { instruction.opcode == Opcode.SGET_WIDE && it.isBase() }
                val color = field?.color()
                val changed = when {
                    field != null && color != null && field.isBrand() -> FrostPalette.brand(color)
                    field != null && color != null && field.isBlue() -> FrostPalette.accent(color)
                    register == gradientRed && instruction is TwoRegisterInstruction ->
                        reds[instruction.registerB]?.let { FrostPalette.brand(it) }
                    else -> null
                }
                if (field?.name?.startsWith("ORANGE_") == true) gradientRed = register + 2
                if (instruction.opcode.setsWideRegister()) {
                    if (field != null && color != null && field.name.startsWith("RED_")) reds[register] = color
                    else reds.remove(register)
                }
                if (changed != null) {
                    code.replaceInstruction(index, BuilderInstruction51l(Opcode.CONST_WIDE, register, packed(changed)))
                    replaced++
                }
            }
        }
        if (themes < 2 || replaced < 10 || screens == 0) {
            throw PatchException("Compose themes were renamed ($themes found, $replaced and $screens colours)")
        }
    }
}
