package dev.jz6.flexboard.patches.features.trackpad

import app.morphe.patcher.patch.bytecodePatch
import dev.jz6.flexboard.patches.shared.Constants.COMPATIBILITY_GBOARD
import dev.jz6.flexboard.patches.shared.basePatch
import dev.jz6.flexboard.patches.shared.forceFlagsOn
import dev.jz6.flexboard.patches.shared.lockPhenotypeFlags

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
 * Kept `default = false`: checked against the dex, not yet watched on a device.
 */
@Suppress("unused")
val spacebarTrackpadPatch = bytecodePatch(
    name = "Spacebar Trackpad",
    description = "Turns on Gboard's unreleased Trackpad mode: swipe on the space bar and keep " +
        "your finger down to move the cursor in any direction, with a magnifier. Replaces the " +
        "left-and-right space bar glide, needs Gboard's Glide cursor control setting on, and adds " +
        "Gboard's own \"Long press spacebar for Trackpad\" switch under Preferences. Not yet " +
        "confirmed on a device. Off by default.",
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
    }
}
