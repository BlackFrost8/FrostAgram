package com.frostagram.patches.display

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.EXTENSION

internal const val TINT = "Lcom/frostagram/extension/Tint;"

private const val APP = "Lcom/instagram/app/InstagramAppShell;"
private val SCREENS = listOf(
    "Lcom/instagram/base/activity/IgFragmentActivity;", "Lcom/instagram/base/activity/IgActivity;",
)

// The colour picked under Theme. Instagram makes a copy of a screen's resources as soon as it
// has its context, so the theme's colours have to be laid over them right before that: in every
// class that wants to know its context. The colours in the code are the colours patch's.
internal val themePatch = bytecodePatch {
    dependsOn(frostResourcesPatch)

    extendWith(EXTENSION)

    execute {
        val hooked = mutableSetOf<String>()
        classDefForEach classes@{ cls ->
            if (cls.type.startsWith("Lcom/frostagram/")) return@classes
            val method = cls.methods.singleOrNull {
                it.name == "attachBaseContext" && it.params == listOf("Landroid/content/Context;") && it.implementation != null
            } ?: return@classes
            val call = if (cls.type.endsWith("Activity;")) "screen" else "load"
            mutableClassDefBy(cls.type).methods.single { it.name == method.name && it.params == method.params }.addInstructions(
                0,
                "invoke-static/range { p1 .. p1 }, $TINT->$call(Landroid/content/Context;)V",
            )
            hooked += cls.type
        }
        (SCREENS + APP).filter { it !in hooked }.let {
            if (it.isNotEmpty()) throw PatchException("No longer told their context: $it")
        }

        if (themedColors.isEmpty()) throw PatchException("No colours for the theme")
        mutableClassDefBy(TINT).methods.single { it.name == "names" }.addInstructions(
            0,
            """
                const-string v0, "${themedColors.entries.joinToString(";") { (tone, names) -> tone + ":" + names.joinToString(",") }}"
                return-object v0
            """,
        )
    }
}
