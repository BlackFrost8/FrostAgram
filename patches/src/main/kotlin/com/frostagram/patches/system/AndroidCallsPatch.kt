package com.frostagram.patches.system

import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION
import com.frostagram.patches.shared.Constants.EXTENSION_PACKAGE

private const val MANAGER = "Landroid/app/NotificationManager;"
private const val NOTIFICATION = "Landroid/app/Notification;"
private const val CLIP = "Landroid/content/ClipData;"
private const val INTENT = "Landroid/content/Intent;"
private const val TEXT = "Ljava/lang/CharSequence;"
private const val PACKAGES = "Landroid/content/pm/PackageManager;"
private const val COMPONENT = "Landroid/content/ComponentName;"
private const val LAUNCH_SCREEN = "Landroid/window/SplashScreen;"

// Android's own method to the one that takes its place. That one is static and takes the
// same registers: the object of a virtual call comes first.
private val REPLACED = mapOf(
    "$MANAGER->notify(Ljava/lang/String;I$NOTIFICATION)V" to
        "$EXTENSION_PACKAGE/FocusSound;->notify(${MANAGER}Ljava/lang/String;I$NOTIFICATION)V",
    "$MANAGER->notify(I$NOTIFICATION)V" to "$EXTENSION_PACKAGE/FocusSound;->notify(${MANAGER}I$NOTIFICATION)V",
    "$CLIP->newPlainText($TEXT$TEXT)$CLIP" to "$EXTENSION_PACKAGE/CleanLinks;->newPlainText($TEXT$TEXT)$CLIP",
    "$INTENT->createChooser($INTENT$TEXT)$INTENT" to "$EXTENSION_PACKAGE/CleanLinks;->createChooser($INTENT$TEXT)$INTENT",
    "$INTENT->createChooser($INTENT${TEXT}Landroid/content/IntentSender;)$INTENT" to
        "$EXTENSION_PACKAGE/CleanLinks;->createChooser($INTENT${TEXT}Landroid/content/IntentSender;)$INTENT",
    "$PACKAGES->setComponentEnabledSetting(${COMPONENT}II)V" to
        "$EXTENSION_PACKAGE/AppIcon;->enable($PACKAGES${COMPONENT}II)V",
    "$PACKAGES->setComponentEnabledSettings(Ljava/util/List;)V" to
        "$EXTENSION_PACKAGE/AppIcon;->enable(${PACKAGES}Ljava/util/List;)V",
    "$LAUNCH_SCREEN->setSplashScreenTheme(I)V" to "$EXTENSION_PACKAGE/AppIcon;->launchScreen(${LAUNCH_SCREEN}I)V",
)

private val OWNERS = REPLACED.keys.map { it.substringBefore("->") }.toSet()

/** Not every version of Instagram makes these: only that they are missing says nothing. */
private val OPTIONAL = listOf("IntentSender", "setComponentEnabledSettings(", "setSplashScreenTheme")

private val CALLS = setOf(
    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE,
    Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE,
)

private val Instruction.replaced: String?
    get() = if (opcode !in CALLS) null else ((this as ReferenceInstruction).reference as? MethodReference)?.let {
        // Most calls are none of these: a look at the class spares putting the rest together.
        if (it.definingClass !in OWNERS) null
        else "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}"
    }?.takeIf { it in REPLACED }

/**
 * What Instagram hands to Android goes through the extension: notifications, which may have to
 * stay silent, links it copies or shares, and which launcher entry and launch screen it has, which
 * is for [com.frostagram.patches.clone.appIconPatch] to say. Android's names cannot be obfuscated,
 * so every place that makes one of these calls is found by the call itself.
 */
@Suppress("unused")
val androidCallsPatch = bytecodePatch(
    name = "Silent focus and clean links",
    description = "Notifications make no sound while everyone is quiet, and links to Instagram " +
        "are copied and shared without the code of who shared them.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        val found = mutableMapOf<String, Int>()
        classDefForEach classes@{ cls ->
            if (cls.type.startsWith("$EXTENSION_PACKAGE/")) return@classes
            if (cls.methods.none { method -> method.implementation?.instructions?.any { it.replaced != null } == true }) {
                return@classes
            }
            for (method in mutableClassDefBy(cls.type).methods) {
                if (method.implementation == null) continue
                method.instructions.toList().forEachIndexed { index, instruction ->
                    val call = instruction.replaced ?: return@forEachIndexed
                    val target = REPLACED.getValue(call)
                    val code = when (instruction) {
                        is RegisterRangeInstruction ->
                            "invoke-static/range { v${instruction.startRegister} .. " +
                                "v${instruction.startRegister + instruction.registerCount - 1} }, $target"
                        is FiveRegisterInstruction ->
                            listOf(
                                instruction.registerC, instruction.registerD, instruction.registerE,
                                instruction.registerF, instruction.registerG,
                            ).take(instruction.registerCount)
                                .joinToString(prefix = "invoke-static { ", postfix = " }, $target") { "v$it" }
                        else -> throw PatchException("Unknown way to call $call")
                    }
                    method.replaceInstruction(index, code)
                    found.merge(call, 1, Int::plus)
                }
            }
        }
        REPLACED.keys.filter { call -> call !in found && OPTIONAL.none { it in call } }.let {
            if (it.isNotEmpty()) throw PatchException("Instagram no longer calls $it")
        }
    }
}
