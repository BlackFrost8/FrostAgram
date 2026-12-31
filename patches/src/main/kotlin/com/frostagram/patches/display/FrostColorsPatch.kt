package com.frostagram.patches.display

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderArrayPayload
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31i
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31t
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

/** Greys that only a light theme has, for its lines and fields. */
private val LIGHT_GREYS = setOf("GRAY_0300", "GRAY_0400", "GRAY_1", "GRAY_2", "GREY_1", "GREY_2")

/** What a dark theme uses for its text, and for what is deleted. */
private val DARK_TONES = mapOf(
    "GRAY_0100" to FrostTone.TEXT, "GRAY_0" to FrostTone.TEXT, "GREY_0" to FrostTone.TEXT,
    "GRAY_0700" to FrostTone.SECOND, "GRAY_4" to FrostTone.SECOND, "GREY_4" to FrostTone.SECOND,
    "RED_0700" to FrostTone.RED, "RED_1000" to FrostTone.RED, "RED_6" to FrostTone.RED,
)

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

/** Put a colour in place of the instruction that loads one, by way of the theme. */
private fun MutableMethod.replaceColor(index: Int, register: Int, color: Int) {
    implementation!!.replaceInstruction(index, BuilderInstruction31i(Opcode.CONST, register, color))
    addInstructions(
        index + 1,
        """
            invoke-static/range { v$register .. v$register }, $TINT->themed(I)I
            move-result v$register
        """,
    )
}

/** The same where it takes two registers: a plain colour, or one packed for Compose, for this element. */
private fun MutableMethod.replaceWideColor(index: Int, register: Int, color: Int, packed: Boolean, tone: FrostTone? = null) {
    val value = if (packed) color.toLong() shl 32 or tone.number else color.toLong() and 0xFFFFFFFFL
    implementation!!.replaceInstruction(index, BuilderInstruction51l(Opcode.CONST_WIDE, register, value))
    addInstructions(
        index + 1,
        """
            invoke-static/range { v$register .. v${register + 1} }, $TINT->${if (packed) "packed" else "themed"}(J)J
            move-result-wide v$register
        """,
    )
}

/** A colour of a theme to be replaced: where, the register, by what, and what it is for. */
private data class Change(val index: Int, val register: Int, val color: Int, val tone: FrostTone?)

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

    dependsOn(frostResourcesPatch, themePatch)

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
                    val before = method.instructions.toList()
                    val filled = before.indices.filter {
                        val target = (before[it] as? BuilderInstruction31t)?.takeIf { fill -> fill.opcode == Opcode.FILL_ARRAY_DATA }
                        (target?.target?.location?.instruction as? ArrayPayload)?.isBrandGradient() == true
                    }.toSet()
                    // From the end: the theme's calls move what comes after them.
                    for ((index, instruction) in before.withIndex().reversed()) {
                        if (index in filled) {
                            val register = (instruction as OneRegisterInstruction).registerA
                            method.addInstructions(index + 1, "invoke-static/range { v$register .. v$register }, $TINT->themed([I)V")
                        } else if (instruction is ArrayPayload && instruction.isBrandGradient()) {
                            method.implementation!!.replaceInstruction(
                                index,
                                BuilderArrayPayload(4, instruction.colors().map { FrostPalette.brand(it!!)!! as Number }),
                            )
                        } else if (single) {
                            val color = instruction.color?.let { FrostPalette.brand(it) } ?: continue
                            val register = (instruction as OneRegisterInstruction).registerA
                            if (instruction.opcode.setsWideRegister()) method.replaceWideColor(index, register, color, packed = false)
                            else method.replaceColor(index, register, color)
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

        var themes = 0
        var dark = 0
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
                    for ((index, instruction) in method.instructions.toList().withIndex().reversed()) {
                        val field = instruction.field ?: continue
                        if (instruction.opcode != Opcode.SGET_WIDE || !field.isBase() || !field.name.startsWith("INDIGO_")) continue
                        val color = field.color()?.let { FrostPalette.accent(it) } ?: continue
                        method.replaceWideColor(
                            index, (instruction as OneRegisterInstruction).registerA, color, packed = true, FrostTone.ofAccent(color),
                        )
                        screens++
                    }
                }
                return@classes
            }
            themes++
            val method = mutableClassDefBy(cls.type).methods.single { it.name == "<clinit>" }
            val changes = mutableListOf<Change>()
            val isDark = method.instructions.none { it.opcode == Opcode.SGET_WIDE && it.field!!.isBase() && it.field!!.name in LIGHT_GREYS }
            // The theme's red is copied into the gradient next to orange, where it alone changes:
            // elsewhere it stands for likes and for deleting.
            val reds = mutableMapOf<Int, Int>()
            var gradientRed = -1
            method.instructions.toList().forEachIndexed { index, instruction ->
                val register = (instruction as? OneRegisterInstruction)?.registerA ?: return@forEachIndexed
                val field = instruction.field?.takeIf { instruction.opcode == Opcode.SGET_WIDE && it.isBase() }
                val color = field?.color()
                var tone: FrostTone? = null
                val changed = when {
                    field != null && color != null && field.isBrand() -> FrostPalette.brand(color)
                    field != null && color != null && field.isBlue() ->
                        FrostPalette.accent(color)?.also { tone = FrostTone.ofAccent(it) }
                    // These keep their look until their element gets a colour of its own. Its cards and
                    // fields pass through Frost.pageColor as they are drawn.
                    field != null && color != null && isDark && field.name in DARK_TONES ->
                        color.also { tone = DARK_TONES[field.name] }
                    register == gradientRed && instruction is TwoRegisterInstruction ->
                        reds[instruction.registerB]?.let { FrostPalette.brand(it) }
                    else -> null
                }
                if (field?.name?.startsWith("ORANGE_") == true) gradientRed = register + 2
                if (instruction.opcode.setsWideRegister()) {
                    if (field != null && color != null && field.name.startsWith("RED_")) reds[register] = color
                    else reds.remove(register)
                }
                if (changed != null) changes += Change(index, register, changed, tone)
            }
            for ((index, register, color, tone) in changes.reversed()) {
                method.replaceWideColor(index, register, color, packed = true, tone)
            }
            if (isDark) dark++
            replaced += changes.size
        }
        if (themes < 2 || dark == 0 || dark == themes || replaced < 10 || screens == 0) {
            throw PatchException("Compose themes were renamed ($themes found, $dark dark, $replaced and $screens colours)")
        }
    }
}
