package com.frostagram.patches.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val TOASTS_CLASS = "Lcom/frostagram/extension/Toasts;"

// Instagram shows its rounded "IGToast" pill through a single android.widget.Toast
// subclass that overrides show() to log and then call super. That override is the
// choke point every one of those popups goes through, so hooking it catches them
// all with one injection.
//
// The anchor is the shape, not the name: the class is obfuscated to LX/<hex>; and
// renamed on every release, but it is the app's only Toast subclass, and its
// override is necessarily named show() with no parameters.
internal object IgToastShowFingerprint : Fingerprint(
    name = "show",
    parameters = emptyList(),
    returnType = "V",
    custom = { _, classDef -> classDef.superclass == "Landroid/widget/Toast;" },
)

private const val SNACK_BAR = "Lcom/instagram/igds/components/snackbar/IgdsSnackBar;"

// Newer popups are a bar at the bottom ("Something went wrong", with Retry). Its presenter
// holds that view and lists of the bars to come: one for those with a button, one for those with two.
private object SnackBarQueueFingerprint : Fingerprint(
    custom = { method, classDef -> classDef.fields.any { it.type == SNACK_BAR } && method.putsItsParameterFirst() },
)

/** Whether this is given one thing and puts that first in a list. */
private fun Method.putsItsParameterFirst(): Boolean {
    val code = implementation ?: return false
    return returnType == "V" && parameterTypes.size == 1 && code.instructions.any {
        (it as? ReferenceInstruction)?.reference?.toString() == "Ljava/util/List;->add(ILjava/lang/Object;)V" &&
            (it as? FiveRegisterInstruction)?.registerE == code.registerCount - 1
    }
}

private object ContactsPromptFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/lang/Integer;", "Z", "Z", "Z"),
    strings = listOf("ci_modal_impression"),
)

private const val CONTEXT = "Landroid/content/Context;"
private const val SCREEN_CONFIG = "Lcom/instagram/bloks/hosting/IgBloksScreenConfig;"

// Reads a page sent by Instagram's server, with its name, back from where it was saved.
private object ScreenFingerprint : Fingerprint(
    parameters = listOf("Landroid/os/Bundle;"),
    strings = listOf("BloksSurfaceProps_appId", "BloksSurfaceProps_isFlattenedBundle"),
    custom = { method, classDef -> method.returnType == classDef.type },
)

private object LocationPermissionKitFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/location/impl/LocationPluginImpl;",
    name = "shouldUseDevicePermissionKit",
    returnType = "Z",
)

@Suppress("unused")
val popupHidingPatch = bytecodePatch(
    name = "Popup hiding",
    description = "Drops Instagram's popups (\"Couldn't refresh feed\"), which a blocked surface " +
        "raises on every failed request, and its pages asking for the contacts and the location. " +
        "Gated on the Instagram popups toggle.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        // Keep location's normal permission request and callbacks; bypass only its extra pre-prompt.
        listOf(
            ContactsPromptFingerprint.method to "android.permission.READ_CONTACTS",
            LocationPermissionKitFingerprint.method to "android.permission.ACCESS_FINE_LOCATION",
        ).forEach { (method, permission) ->
            if ((method.implementation?.registerCount ?: 0) <= method.parameterTypes.size + 1) {
                throw PatchException("Permission prompt has no free register")
            }
            val suppressed = if (method.returnType == "V") "return-void" else "const/4 v0, 0\nreturn v0"
            method.addInstructionsWithLabels(
                0,
                """
                    const-string v0, "$permission"
                    invoke-static { v0 }, $TOASTS_CLASS->shouldSuppressPermission(Ljava/lang/String;)Z
                    move-result v0
                    if-eqz v0, :show
                    $suppressed
                    :show
                    nop
                """,
            )
        }

        // The "Set up on new device" pages, for the contacts and the location, are screens
        // sent by Instagram's server. A screen's name travels in its own class, and every
        // full page is opened by a static method that is given it and returns nothing.
        val screen = ScreenFingerprint.classDef.type
        val openers = mutableListOf<Pair<String, List<String>>>()
        classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                if (AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
                    method.params.take(3) == listOf(CONTEXT, screen, SCREEN_CONFIG)
                ) {
                    openers += classDef.type to listOf(method.name) + method.params
                }
            }
        }
        if (openers.isEmpty()) throw PatchException("Instagram has no method that opens a page")
        for ((type, signature) in openers) {
            mutableClassDefBy(type).methods.single {
                it.name == signature.first() && it.params == signature.drop(1) && it.returnType == "V"
            }.apply {
                if (implementation!!.registerCount - params.size < 1) throw PatchException("No free register to open a page")
                addInstructionsWithLabels(
                    0,
                    """
                        invoke-static/range { p1 .. p1 }, $TOASTS_CLASS->isSetupPage(Ljava/lang/Object;)Z
                        move-result v0
                        if-eqz v0, :open
                        return-void
                    """,
                    ExternalLabel("open", getInstruction(0)),
                )
            }
        }

        mutableClassDefBy(SnackBarQueueFingerprint.classDef.type).methods.filter { it.putsItsParameterFirst() }.forEach { method -> method.apply {
            if (implementation!!.registerCount < 3) throw PatchException("Instagram's snack bar has no free register")
            addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, $TOASTS_CLASS->shouldSuppressBar()Z
                    move-result v0
                    if-eqz v0, :show
                    return-void
                """,
                ExternalLabel("show", getInstruction(0)),
            )
        } }

        IgToastShowFingerprint.method.apply {
            val registerCount = implementation?.registerCount
                ?: throw PatchException("Instagram's toast show() has no implementation")
            // show() takes no arguments, so `this` is the single parameter register
            // (parameters live in the highest registers) and v0 is free at entry.
            if (registerCount < 2) {
                throw PatchException("Instagram's toast show() has no free register")
            }

            addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, $TOASTS_CLASS->shouldSuppress()Z
                    move-result v0
                    if-eqz v0, :show
                    return-void
                    :show
                    nop
                """,
            )
        }
    }
}
