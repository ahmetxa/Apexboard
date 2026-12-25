package dev.jz6.flexboard.patches.features.trackpad

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import dev.jz6.flexboard.patches.shared.Constants.COMPATIBILITY_GBOARD
import dev.jz6.flexboard.patches.shared.basePatch
import dev.jz6.flexboard.patches.shared.calledDescriptors
import dev.jz6.flexboard.patches.shared.fieldReferenceOrNull
import dev.jz6.flexboard.patches.shared.forceFlagsOn
import dev.jz6.flexboard.patches.shared.lockPhenotypeFlags
import dev.jz6.flexboard.patches.shared.methodDescriptorOrNull
import dev.jz6.flexboard.patches.shared.methodsMatching
import dev.jz6.flexboard.patches.shared.opcodeName
import dev.jz6.flexboard.patches.shared.overwriteWithConstantReturn
import dev.jz6.flexboard.patches.shared.sole
import dev.jz6.flexboard.patches.shared.stringOrNull
import dev.jz6.flexboard.patches.shared.toDescriptor

/** The handler the space bar gets while `free_cursor` is on: it decides when the Trackpad opens. */
private const val TRIGGER_HANDLER =
    "Lcom/google/android/libraries/inputmethod/freecursor/TriggerFreeCursorMotionEventHandler;"

/** What Gboard's own table of keyboard states calls the bit [openInEmptyEditors] is about. */
private const val EDITOR_EMPTY = "EDITOR_EMPTY"

/**
 * Turns on Gboard's Trackpad mode (`free_cursor`): the space bar moves the cursor in any direction,
 * with a magnifier, instead of only gliding left and right.
 *
 * ## Verified DEX and resource behaviour (`18.8.4`)
 * - Everything behind the flag is in the APK. `Loow;->a` has two readers, both module definitions:
 *   `Lizg;` registers the keyboard extension (`Lopk;`, which opens `FreeCursorKeyboard`) and `Lkmk;`
 *   its usage metrics. Neither asks for a model, a download, an allowlist or a server.
 * - The layouts pick the space bar's handler by the same name. One attaches
 *   `ScrubMoveMotionEventHandler` under `<if free_cursor="false">` and
 *   `TriggerFreeCursorMotionEventHandler` otherwise, both behind Gboard's own **Glide cursor
 *   control** preference (`enable_scrub_move`).
 * - Those conditions *declare the flag a second time*, from the string resource `free_cursor=false`,
 *   and so does the settings screen before it shows its "Long press spacebar for Trackpad" row.
 *   Stock Gboard throws when two declarations disagree on the default. The lock [forceFlagsOn]
 *   registers is what keeps the patched default whichever declaration runs first; see
 *   `emitPhenotypeFlagLocks`.
 * - The flag's zero is read again by `free_cursor_lock_mode`, `free_cursor_trackpadlike` and
 *   `free_cursor_entry_grace_enabled`, hence `isolating`. Those three stay at their stock values.
 *
 * `free_cursor_del_swipe_delete` is locked at its stock `false`. Turned on, it makes the Trackpad
 * claim swipes that start on backspace as well, and drops `ScrubDeleteMotionEventHandler` from one
 * layout: the handler Swipe Left to Delete and Swipe Right to Undo are built on.
 *
 * The flag alone was reported as doing nothing, because it was tried where most people would try
 * it, in an empty search box. [openInEmptyEditors] is the answer to that.
 */
@Suppress("unused")
val spacebarTrackpadPatch = bytecodePatch(
    name = "Spacebar Trackpad",
    description = "Turns on Gboard's unreleased Trackpad mode: long-press the space bar, or swipe " +
        "on it and keep your finger down, to move the cursor in any direction with a magnifier. " +
        "Replaces the left-and-right space bar glide, needs Gboard's Glide cursor control setting " +
        "on, and adds Gboard's own \"Long press spacebar for Trackpad\" switch under Preferences. " +
        "Off by default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        forceFlagsOn(
            "free_cursor",
            isolating = setOf(
                "free_cursor",
            ),
        )

        lockPhenotypeFlags(
            "free_cursor_del_swipe_delete",
        )

        openInEmptyEditors()
    }
}

/**
 * Lets the Trackpad open when there is no text around the cursor.
 *
 * Stock Gboard refuses, and does it silently. The trigger drops the swipe, and its event filter
 * swallows the long press as well, so the space bar does nothing at all: no pad, no vibration, and
 * not the keyboard picker a long press used to open. Nothing tells that apart from a patch that did
 * not apply.
 *
 * `EDITOR_EMPTY` also covers more than empty boxes. It is set when one character either side of the
 * cursor cannot be read, which is what every app that never reports its text looks like.
 *
 * Both refusals ask the same predicate, which has six siblings with the same signature, so it is
 * found by what it tests rather than by its letter: the state table spells the bit's name out, and
 * the class it registers with holds the test. Only the Trackpad asks it. The state itself is left
 * alone, and the pad already copes with having no text: the magnifier hides itself and moves
 * between lines are dropped.
 */
private fun BytecodePatchContext.openInEmptyEditors() {
    val table = methodsMatching { method -> method.body().any { it.stringOrNull() == EDITOR_EMPTY } }
        .sole { "Expected one method naming the $EDITOR_EMPTY keyboard state, found $it" }
    val names = table.body()
    val named = names.indexOfFirst { it.stringOrNull() == EDITOR_EMPTY }
    val bit = (names.getOrNull(named + 1) as? WideLiteralInstruction)?.wideLiteral
    val register = names.getOrNull(named + 2)?.methodDescriptorOrNull()
    check(bit?.countOneBits() == 1 && register?.endsWith("(Ljava/lang/String;J)V") == true) {
        "${table.toDescriptor()} no longer registers $EDITOR_EMPTY as a name, one bit, and a call"
    }

    val owner = register.substringBefore("->")
    val predicate = (classDefByOrNull(owner) ?: error("$owner is not in the APK")).methods
        .filter { it.testsOnly(bit) }
        .sole { "Expected one test for $EDITOR_EMPTY on $owner, found $it" }
        .toDescriptor()

    val askers = methodsMatching { predicate in it.calledDescriptors() }
    check(askers.isNotEmpty() && askers.all { asker -> asker.body().any { it.belongsToTheTrigger() } }) {
        "$predicate is asked by ${askers.map { it.toDescriptor() }}, and not all of those are the " +
            "Trackpad's — answering it here would change something else"
    }

    mutableClassDefBy(owner).methods.single { it.toDescriptor() == predicate }
        .overwriteWithConstantReturn(0, predicate)
}

private fun Method.body(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

/** A static `(J)Z` that loads [bit] and no other wide constant, and calls nothing. */
private fun Method.testsOnly(bit: Long): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) && returnType == "Z" &&
        parameterTypes.map(Any::toString) == listOf("J") &&
        calledDescriptors().isEmpty() &&
        body().filter { it.opcodeName().startsWith("CONST_WIDE") }
            .map { (it as WideLiteralInstruction).wideLiteral } == listOf(bit)

private fun Instruction.belongsToTheTrigger(): Boolean = fieldReferenceOrNull()?.type == TRIGGER_HANDLER
