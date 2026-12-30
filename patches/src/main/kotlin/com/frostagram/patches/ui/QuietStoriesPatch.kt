package com.frostagram.patches.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.frostagram.patches.quoicouview.addBridge
import com.frostagram.patches.quoicouview.params
import com.frostagram.patches.shared.Constants.COMPATIBILITY_INSTAGRAM
import com.frostagram.patches.shared.Constants.EXTENSION

private const val STORIES = "Lcom/frostagram/extension/QuietStories;"
private const val SESSION = "Lcom/instagram/common/session/UserSession;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

/** One picture or video of an entry. */
private const val ITEM = "Lcom/instagram/model/reels/ReelItem;"

/** A person's stories as sent by the server. */
private const val RESPONSE = "Lcom/instagram/model/reels/ReelResponseItemIntf;"

// Instagram's record, on the phone, of how far each person's story was watched. It names
// the task that writes it to storage.
private object WatchedStoriesFingerprint : Fingerprint(
    name = "<init>",
    strings = listOf("LocalReelSeenStateSerialize"),
)

// Reads the list of people from the story store and hands it to the tray, whether that
// is the view one or the Compose one.
private object TrayRefreshFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("MainFeedReelTrayController.refreshStoriesTrayAdapter"),
)

// The view tray's list, also set without going through the refresh above.
private object TrayListFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(LIST, SESSION),
    strings = listOf("BaseReelTrayAdapter.setReels"),
)

// Writes such an answer out by name, which tells its obfuscated getters apart.
private object ResponseNamesFingerprint : Fingerprint(
    returnType = "Ljava/util/Map;",
    strings = listOf("muted", "meta_gallery_stories_midcard"),
    custom = { method, _ -> method.params.lastOrNull() == RESPONSE },
)

/** An interface and every interface it extends. */
private fun app.morphe.patcher.patch.BytecodePatchContext.interfaces(type: String): Set<String> {
    val seen = linkedSetOf<String>()
    fun visit(name: String) {
        if (!name.startsWith("L") || !seen.add(name)) return
        runCatching { classDefBy(name) }.getOrNull()?.interfaces?.forEach { visit(it) }
    }
    visit(type)
    return seen
}

@Suppress("unused")
val quietStoriesPatch = bytecodePatch(
    name = "Quiet stories",
    description = "Keeps watched stories watched, and lets the people chosen in Quiet chats leave " +
        "the story tray once theirs was watched.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    extendWith(EXTENSION)

    execute {
        // --- Watched stories stay watched -------------------------------------------------

        // With a new tray comes the server's own idea of what was watched. When that is
        // behind the phone's for too long, the record goes back to the server's and the ring
        // lights up again. The server is behind whenever its report got lost or was not
        // sent at all (Ghost mode), so the record only moves forward now.
        val recordType = WatchedStoriesFingerprint.classDef.type
        val record = mutableClassDefBy(recordType)
        val goBack = record.methods.singleOrNull {
            it.returnType == "V" && it.params.size == 4 && it.params.drop(1).all { type -> type == "J" }
        } ?: throw PatchException("Watched stories record has no single way back")
        val reelType = goBack.params.first()
        goBack.addInstructions(0, "return-void")

        val watched = record.methods.singleOrNull {
            it.returnType == "V" && it.params == listOf(STRING, "J")
        } ?: throw PatchException("Watched stories record has no single way forward")
        watched.addInstructions(0, "invoke-static/range { p1 .. p1 }, $STORIES->onStorySeen($STRING)V")

        // --- The tray's people ----------------------------------------------------------------

        val refresh = TrayRefreshFingerprint.method
        val trayType = TrayRefreshFingerprint.classDef.type
        if (!AccessFlags.STATIC.isSet(refresh.accessFlags) || refresh.params != listOf(trayType, "Z")) {
            throw PatchException("Tray refresh is no longer a static method on its controller")
        }
        val tray = mutableClassDefBy(trayType)
        val session = tray.fields.singleOrNull { it.type == SESSION && !AccessFlags.STATIC.isSet(it.accessFlags) }
            ?: throw PatchException("Tray controller has no single user session")
        val show = tray.methods.singleOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.params == listOf(trayType, LIST)
        } ?: throw PatchException("Tray controller has no single way to show a list")
        val registers = show.implementation!!.registerCount
        if (registers < 3 || registers > 16) throw PatchException("Tray list has no free register")
        show.addInstructions(
            0,
            """
                iget-object v0, p0, $trayType->${session.name}:$SESSION
                invoke-static { p1, v0 }, $STORIES->onTray($LIST$OBJECT)$LIST
                move-result-object p1
            """,
        )
        TrayListFingerprint.method.addInstructions(
            0,
            """
                invoke-static/range { p1 .. p2 }, $STORIES->onTray($LIST$OBJECT)$LIST
                move-result-object p1
            """,
        )

        val resume = tray.methods.singleOrNull { it.name == "onResume" && it.params.isEmpty() && it.returnType == "V" }
            ?: throw PatchException("Tray controller has no onResume()")
        resume.addInstructions(0, "invoke-static/range { p0 .. p0 }, $STORIES->onTrayResumed($OBJECT)V")

        // --- Reading an entry --------------------------------------------------------------------

        val reel = classDefBy(reelType)
        if (reel.methods.none { it.name == "getId" && it.params.isEmpty() && it.returnType == STRING }) {
            throw PatchException("Story entry has no getId()")
        }
        // "Was everything watched". Your own entry and the first-run one are exceptions in it.
        val isWatched = reel.methods.singleOrNull { method ->
            method.returnType == "Z" && method.params == listOf(SESSION) &&
                method.implementation?.instructions?.mapNotNull {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
                }?.containsAll(listOf("add_to_story", "NUX")) == true
        } ?: throw PatchException("Story entry has no single watched check")

        // The time of an entry's last picture, which that check compares with the record, and the
        // record itself: a store of times by entry id. An entry not loaded yet has no time.
        val entryTime = isWatched.implementation!!.instructions.mapNotNull {
            ((it as? ReferenceInstruction)?.reference as? FieldReference)
                ?.takeIf { field -> it.opcode == Opcode.IGET_WIDE && field.definingClass == reelType && field.type == "J" }
        }.map { it.name }.distinct().singleOrNull() ?: throw PatchException("Watched check has no single entry time")
        val checkCode = isWatched.implementation!!.instructions.toList()
        fun checkCalls(matches: (MethodReference) -> Boolean) = checkCode
            .mapNotNull { ((it as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf(matches) }
            .distinctBy { it.toString() }.singleOrNull()
        val getItems = checkCalls {
            it.definingClass == reelType && it.returnType == LIST && it.parameterTypes.map { p -> p.toString() } == listOf(SESSION)
        } ?: throw PatchException("Watched check no longer reads the entry's stories")
        val getItemTime = checkCalls { it.definingClass == ITEM && it.returnType == "J" && it.parameterTypes.isEmpty() }
            ?: throw PatchException("Watched check no longer reads a story's time")
        val mediaIds = checkCode.mapNotNull {
            ((it as? ReferenceInstruction)?.reference as? FieldReference)
                ?.takeIf { field -> field.definingClass == reelType && field.type == "Ljava/util/ArrayList;" }
        }.map { it.name }.distinct().singleOrNull() ?: throw PatchException("Watched check has no single list of ids")

        // The check's answer, which the tray and every ring go by.
        val compare = checkCode.withIndex().singleOrNull { (_, instruction) ->
            ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                it.returnType == "Z" && it.parameterTypes.map { p -> p.toString() } == listOf(reelType, "J")
            } == true
        }?.index ?: throw PatchException("Watched check has no single comparison")
        val answer = checkCode[compare + 1].takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction
            ?: throw PatchException("Watched check does not use its comparison")
        if (isWatched.implementation!!.registerCount > 16) throw PatchException("Watched check uses too many registers")
        mutableClassDefBy(reelType).methods.single { it.name == isWatched.name && it.params == isWatched.params }
            .addInstructions(
                compare + 2,
                """
                    invoke-static { p0, p1, v${answer.registerA} }, $STORIES->onWatchedCheck($OBJECT${OBJECT}Z)Z
                    move-result v${answer.registerA}
                """,
            )

        val getRecord = record.methods.singleOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == recordType && it.params == listOf(SESSION)
        } ?: throw PatchException("Watched stories record has no single getter")
        val (recordStore, getTime) = record.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.mapNotNull { field ->
            runCatching { classDefBy(field.type) }.getOrNull()?.methods?.singleOrNull {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "J" && it.params == listOf(STRING)
            }?.let { field to it }
        }.singleOrNull() ?: throw PatchException("Watched stories record has no single store of times")

        // "Did you mute this person's stories": the field filled from the server's "muted",
        // right after it was read for the last time.
        val names = ResponseNamesFingerprint.method.implementation!!.instructions.toList()
        val getMuted = names.drop(
            names.indexOfFirst { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "muted" },
        ).firstNotNullOfOrNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
            ?.takeIf { it.definingClass == RESPONSE && it.returnType == "Ljava/lang/Boolean;" }
            ?: throw PatchException("Server answer has no muted getter")
        val muted = reel.methods.filter { it.returnType == "V" && RESPONSE in it.params }.mapNotNull { method ->
            val code = method.implementation?.instructions?.toList().orEmpty()
            val read = code.indexOfLast {
                val called = (it as? ReferenceInstruction)?.reference as? MethodReference
                called?.definingClass == RESPONSE && called.name == getMuted.name
            }
            if (read < 0) return@mapNotNull null
            code.drop(read).take(12).firstOrNull { it.opcode == Opcode.IPUT_BOOLEAN }
                ?.let { (it as ReferenceInstruction).reference as FieldReference }
                ?.takeIf { it.definingClass == reelType }?.name
        }.distinct().singleOrNull() ?: throw PatchException("Story entry has no single muted field")

        // The tray's source of people. Scrolling asks it whether that is far enough for more, and
        // if so to get them, for the surface of that name. It ignores a call while it is at it.
        val (sourceField, getMore) = tray.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }
            .firstNotNullOfOrNull { field ->
                interfaces(field.type).firstNotNullOfOrNull { type ->
                    val source = runCatching { classDefBy(type) }.getOrNull()
                    val asks = source?.methods?.any {
                        it.returnType == "Z" && it.params == listOf("Ljava/lang/Integer;", "I", "I")
                    } == true
                    source?.methods?.singleOrNull { it.returnType == "V" && it.params == listOf(STRING) }
                        ?.takeIf { asks }?.let { field to it }
                }
            } ?: throw PatchException("Story tray has no source of more people")

        mutableClassDefBy(STORIES).apply {
            fun fill(name: String, parameters: List<String>, returns: String, registers: Int, smali: String) {
                val stub = methods.singleOrNull {
                    it.name == name && it.params == parameters && it.returnType == returns
                } ?: throw PatchException("Extension has no $name stub")
                methods.remove(stub)
                addBridge(name, parameters, returns, registers, smali, stub.accessFlags)
            }

            fill(
                "reelId", listOf(OBJECT), STRING, 2,
                """
                    check-cast p0, $reelType
                    invoke-virtual { p0 }, $reelType->getId()$STRING
                    move-result-object v0
                    return-object v0
                """,
            )
            fill(
                "isMuted", listOf(OBJECT), "Z", 2,
                """
                    check-cast p0, $reelType
                    iget-boolean v0, p0, $reelType->$muted:Z
                    return v0
                """,
            )
            fill(
                "isWatched", listOf(OBJECT, OBJECT), "Z", 3,
                """
                    check-cast p0, $reelType
                    check-cast p1, $SESSION
                    invoke-virtual { p0, p1 }, $reelType->${isWatched.name}($SESSION)Z
                    move-result v0
                    return v0
                """,
            )
            fill(
                "lastTime", listOf(OBJECT), "J", 3,
                """
                    check-cast p0, $reelType
                    iget-wide v0, p0, $reelType->$entryTime:J
                    return-wide v0
                """,
            )
            fill(
                "loadedUntil", listOf(OBJECT, OBJECT), "J", 4,
                """
                    check-cast p0, $reelType
                    check-cast p1, $SESSION
                    invoke-virtual { p0, p1 }, $reelType->${getItems.name}($SESSION)$LIST
                    move-result-object v0
                    invoke-interface { v0 }, $LIST->size()I
                    move-result v1
                    if-eqz v1, :none
                    add-int/lit8 v1, v1, -0x1
                    invoke-interface { v0, v1 }, $LIST->get(I)$OBJECT
                    move-result-object v0
                    check-cast v0, $ITEM
                    invoke-virtual { v0 }, $ITEM->${getItemTime.name}()J
                    move-result-wide v0
                    return-wide v0
                    :none
                    const-wide/16 v0, 0x0
                    return-wide v0
                """,
            )
            fill(
                "mediaIds", listOf(OBJECT), LIST, 2,
                """
                    check-cast p0, $reelType
                    iget-object v0, p0, $reelType->$mediaIds:Ljava/util/ArrayList;
                    return-object v0
                """,
            )
            fill(
                "watchedUntil", listOf(OBJECT, OBJECT), "J", 4,
                """
                    check-cast p0, $reelType
                    check-cast p1, $SESSION
                    invoke-static { p1 }, $recordType->${getRecord.name}($SESSION)$recordType
                    move-result-object v0
                    iget-object v0, v0, $recordType->${recordStore.name}:${recordStore.type}
                    invoke-virtual { p0 }, $reelType->getId()$STRING
                    move-result-object v1
                    invoke-virtual { v0, v1 }, ${recordStore.type}->${getTime.name}($STRING)J
                    move-result-wide v0
                    return-wide v0
                """,
            )
            fill(
                "ownId", listOf(OBJECT), STRING, 2,
                """
                    check-cast p0, $SESSION
                    invoke-virtual { p0 }, $SESSION->getUserId()$STRING
                    move-result-object v0
                    return-object v0
                """,
            )
            fill(
                "refreshTray", listOf(OBJECT), "V", 2,
                """
                    check-cast p0, $trayType
                    const/4 v0, 0x0
                    invoke-static { p0, v0 }, $trayType->${refresh.name}(${trayType}Z)V
                    return-void
                """,
            )
            fill(
                "loadMore", listOf(OBJECT), "V", 3,
                """
                    check-cast p0, $trayType
                    iget-object v0, p0, $trayType->${sourceField.name}:${sourceField.type}
                    const-string v1, "feed_timeline"
                    invoke-interface { v0, v1 }, ${getMore.definingClass}->${getMore.name}($STRING)V
                    return-void
                """,
            )
        }
    }
}
