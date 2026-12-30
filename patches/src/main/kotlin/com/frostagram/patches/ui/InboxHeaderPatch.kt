package com.frostagram.patches.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.frostagram.patches.quoicouview.addBridge
import com.frostagram.patches.quoicouview.igListModelType
import com.frostagram.patches.quoicouview.isListModel
import com.frostagram.patches.quoicouview.methodRef
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.quoicouview.quoicouviewPatch
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val HEADER = "Lcom/frostagram/extension/InboxHeader;"
private const val OBJECT = "Ljava/lang/Object;"

// What a tap on "Requests" does: logs this action, then opens the page.
private object OpenRequestsFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(),
    strings = listOf("clicked_requests_button"),
)

private fun Any.reference() = (this as? ReferenceInstruction)?.reference
private fun Method.code() = implementation?.instructions?.toList().orEmpty()

@Suppress("unused")
val inboxHeaderPatch = bytecodePatch(
    name = "Inbox header",
    description = "Lets the Messages page do without its search bar and the row that says " +
        "\"Messages\" and \"Requests\". The requests stay reachable from the quiet chats button.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    // Tells the search bar's row apart.
    dependsOn(quoicouviewPatch)

    execute {
        // --- The row with "Messages" and "Requests" ---------------------------------------

        // The inbox is put together from sections, an enum that kept its names. Each has a class
        // that hands its name to the constructor and holds the row it shows.
        val sections = mutableListOf<Pair<String, String>>()
        classDefForEach { classDef ->
            if (classDef.superclass != "Ljava/lang/Enum;") return@classDefForEach
            val code = classDef.methods.firstOrNull { it.name == "<clinit>" }?.code() ?: return@classDefForEach
            val names = code.map { (it.reference() as? StringReference)?.string }
            if ("SEARCH_BAR" !in names) return@classDefForEach
            val at = names.indexOf("INBOX_HEADER")
            if (at < 0) return@classDefForEach
            val kept = code.drop(at).firstOrNull { it.opcode == Opcode.SPUT_OBJECT }
            (kept?.reference() as? FieldReference)?.let { sections += classDef.type to it.name }
        }
        val (sectionType, sectionField) = sections.singleOrNull()
            ?: throw PatchException("Expected one list of inbox sections, found ${sections.size}")
        val modelType = igListModelType()
        val rows = mutableSetOf<String>()
        classDefForEach { classDef ->
            val named = classDef.methods.any { method ->
                method.name == "<init>" && method.code().any {
                    it.opcode == Opcode.SGET_OBJECT && (it.reference() as? FieldReference)?.let { field ->
                        field.definingClass == sectionType && field.name == sectionField
                    } == true
                }
            }
            if (named) rows += classDef.fields.map { it.type }.filter { it.startsWith("L") }
        }
        val heading = rows.filter { isListModel(it, modelType) }.singleOrNull()
            ?: throw PatchException("The inbox header holds no single row")
        val count = classDefBy(heading).fields.singleOrNull {
            it.type == "I" && !AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: throw PatchException("The inbox header has no single count of requests")

        // --- Opening the requests ------------------------------------------------------------

        val open = OpenRequestsFingerprint.method
        if (AccessFlags.STATIC.isSet(open.accessFlags)) throw PatchException("Opening the requests became static")
        val actions = OpenRequestsFingerprint.classDef.type

        // Its class has no constructor of its own, so it is caught where it is made.
        val makers = mutableListOf<Pair<String, Method>>()
        classDefForEach { classDef ->
            classDef.methods.forEach { method ->
                if (method.code().any { it.opcode == Opcode.NEW_INSTANCE && it.reference().toString() == actions }) {
                    makers += classDef.type to method
                }
            }
        }
        if (makers.isEmpty()) throw PatchException("Nothing makes the inbox's actions")
        makers.forEach { (type, maker) ->
            mutableClassDefBy(type).methods.single {
                it.name == maker.name && it.params == maker.params && it.returnType == maker.returnType
            }.apply {
                val code = instructions.toList()
                code.indices.filter {
                    code[it].opcode == Opcode.NEW_INSTANCE && code[it].reference().toString() == actions
                }.reversed().forEach { made ->
                    val register = (code[made] as OneRegisterInstruction).registerA
                    val ready = (made + 1 until code.size).firstOrNull {
                        methodRef(code[it].reference())?.name == "<init>"
                    } ?: throw PatchException("The inbox's actions are never set up")
                    addInstructions(
                        ready + 1,
                        "invoke-static/range { v$register .. v$register }, $HEADER->onActions($OBJECT)V",
                    )
                }
            }
        }

        // --- The extension's stubs ---------------------------------------------------------------

        mutableClassDefBy(HEADER).apply {
            fun fill(name: String, returns: String, smali: String) {
                val stub = methods.singleOrNull {
                    it.name == name && it.params == listOf(OBJECT) && it.returnType == returns
                } ?: throw PatchException("Extension has no $name stub")
                methods.remove(stub)
                addBridge(name, listOf(OBJECT), returns, registers = 2, smali, stub.accessFlags)
            }

            fill("isHeading", "Z", """
                instance-of v0, p0, $heading
                return v0
            """)
            fill("requestsIn", "I", """
                check-cast p0, $heading
                iget v0, p0, $heading->${count.name}:I
                return v0
            """)
            fill("open", "V", """
                check-cast p0, $actions
                invoke-virtual { p0 }, $actions->${open.name}()V
                return-void
            """)
        }
    }
}
