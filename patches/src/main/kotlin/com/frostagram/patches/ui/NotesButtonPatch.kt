package com.frostagram.patches.ui

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.frostagram.patches.quoicouview.addBridge
import com.frostagram.patches.quoicouview.igAdapterAddDefinition
import com.frostagram.patches.quoicouview.igAdapterConstructor
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val NOTES = "Lcom/frostagram/extension/NotesButton;"
private const val OBJECT = "Ljava/lang/Object;"
private const val CLASS = "Ljava/lang/Class;"
private const val VIEW = "Landroid/view/View;"
private const val INFLATER = "Landroid/view/LayoutInflater;"
private const val GROUP = "Landroid/view/ViewGroup;"

@Suppress("unused")
val notesButtonPatch = bytecodePatch(
    name = "Notes button",
    description = "Lets the Messages page show everyone's notes in a card that opens from a button, " +
        "drawn by Instagram's own row type for them, instead of in a row above the chats.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    dependsOn(notesTrayPatch)

    execute {
        // --- What a list's row type looks like in this version ---------------------------

        val adapterInit = igAdapterConstructor()
        val builderType = adapterInit.params.single()
        val typeOfRow = igAdapterAddDefinition(builderType).params.single()
        val rowType = classDefBy(typeOfRow)
        val create = rowType.methods.singleOrNull { it.params == listOf(INFLATER, GROUP) }
            ?: throw PatchException("Row type has no create method")
        val holderType = create.returnType
        val model = rowType.methods.singleOrNull { it.params.isEmpty() && it.returnType == CLASS }
            ?: throw PatchException("Row type has no model-class method")
        val bind = rowType.methods.singleOrNull {
            it.returnType == "V" && it.params.size == 2 && it.params[0] == holderType
        } ?: throw PatchException("Row type has no bind method")
        val view = classDefBy(holderType).fields.singleOrNull {
            it.type == VIEW && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: throw PatchException("View holder has no item view field")
        val rowTypes = classDefBy(builderType).fields.singleOrNull {
            it.type == "Ljava/util/List;" && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: throw PatchException("List builder does not keep its row types in one list")
        val notes = NotesTrayBindFingerprint.method.params.single()

        // --- Every list set up shows its row types; the inbox's has the one for notes -------

        adapterInit.addInstructions(
            0,
            """
                move-object/from16 v0, p1
                iget-object v0, v0, $builderType->${rowTypes.name}:Ljava/util/List;
                invoke-static { v0 }, $NOTES->onRowTypes(Ljava/util/List;)V
            """,
        )

        // --- The extension's stubs --------------------------------------------------------

        mutableClassDefBy(NOTES).apply {
            fun rewrite(name: String, parameters: List<String>, returnType: String, registers: Int, smali: String) {
                val stub = methods.singleOrNull {
                    it.name == name && it.params == parameters && it.returnType == returnType
                } ?: throw PatchException("Extension has no $name stub")
                methods.remove(stub)
                addBridge(name, parameters, returnType, registers, smali, stub.accessFlags)
            }

            rewrite("notesModel", emptyList(), CLASS, 1, """
                const-class v0, $notes
                return-object v0
            """)
            rewrite("rowModel", listOf(OBJECT), CLASS, 2, """
                check-cast p0, $typeOfRow
                invoke-virtual { p0 }, $typeOfRow->${model.name}()$CLASS
                move-result-object v0
                return-object v0
            """)
            rewrite("createRow", listOf(OBJECT, INFLATER, GROUP), OBJECT, 4, """
                check-cast p0, $typeOfRow
                invoke-virtual { p0, p1, p2 }, $typeOfRow->${create.name}($INFLATER$GROUP)$holderType
                move-result-object v0
                return-object v0
            """)
            rewrite("rowView", listOf(OBJECT), VIEW, 2, """
                check-cast p0, $holderType
                iget-object v0, p0, $holderType->${view.name}:$VIEW
                return-object v0
            """)
            rewrite("bindRow", listOf(OBJECT, OBJECT, OBJECT), "V", 4, """
                check-cast p0, $typeOfRow
                check-cast p1, $holderType
                check-cast p2, ${bind.params[1]}
                invoke-virtual { p0, p1, p2 }, $typeOfRow->${bind.name}($holderType${bind.params[1]})V
                return-void
            """)
        }
    }
}
