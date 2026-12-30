package com.frostagram.patches.display

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val PRESS = "Lcom/frostagram/extension/Press;"

// Instagram's standard button: Follow, Message, Edit profile and nearly every other one with
// a word on it. It redraws itself as it is pressed, so it has its own setPressed().
private object ButtonPressedFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/igds/components/button/IgdsButton;",
    name = "setPressed",
    parameters = listOf("Z"),
    returnType = "V",
)

@Suppress("unused")
val buttonPressPatch = bytecodePatch(
    name = "Button press",
    description = "Has Instagram's buttons give way under a finger and spring back, like FrostAgram's own.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        ButtonPressedFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p1 }, $PRESS->onPressed(Landroid/view/View;Z)V",
        )
    }
}
