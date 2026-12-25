package dev.jz6.flexboard.patches.features.localflags

import app.morphe.patcher.patch.bytecodePatch
import dev.jz6.flexboard.patches.shared.Constants.COMPATIBILITY_GBOARD
import dev.jz6.flexboard.patches.shared.basePatch
import dev.jz6.flexboard.patches.shared.forceFlagsOn

/*
 * Small behaviours Gboard 18.8.4 ships finished and switched off, one opt-in patch each.
 *
 * What admits a flag here is the rule `HiddenFeaturesPatch` learned from five that did nothing: it
 * has to gate code already in the APK. Each was followed from its declaration to every reader in
 * the 18.8.4 dex, and none of those paths asks for a model, a download, an allowlist, an account or
 * a server. Preflight pins that each still ships off and still has a reader.
 *
 * All five have since been watched working on a phone; `docs/phenotype-flags.md` says how each was
 * tried. They stay separate and off by default because each changes how something already works,
 * and most of them show nothing until the one moment they are for.
 */

/**
 * `enable_remove_suggestion_v2` — `CandidateViewBuilder` (`Lton;->c`) hands the long-press popup
 * layout `0x7f0e0631` instead of `0x7f0e0630`. Both inflate `DragConfirmationPopupView`; the second
 * one sets `useV2Layout`, which is a 24dp icon beside one line of text rather than a 60–88dp round
 * bin below it.
 *
 * It has nothing to show while Suggested Settings keeps word suggestions off, so the description
 * says so.
 */
@Suppress("unused")
val compactRemoveSuggestionPopupPatch = bytecodePatch(
    name = "Compact Remove Suggestion Popup",
    description = "Swaps the large round bin Gboard shows when you long-press a suggestion for its " +
        "newer compact popup, a small icon beside the text. Removing a suggestion works the same " +
        "way. Needs Gboard's Word suggestions on, which Suggested Settings turns off. Off by " +
        "default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        forceFlagsOn(
            "enable_remove_suggestion_v2",
        )
    }
}

/**
 * `revert_premature_long_press` — read by the key-up handler (`Lqmg;->s`). When a long press has
 * already fired, it compares the key's own down and up event times with the long-press delay, and
 * if the finger was up in time restores the tap action. The timer runs on the main thread, so a
 * stall there is what makes the two disagree.
 */
@Suppress("unused")
val revertPrematureLongPressPatch = bytecodePatch(
    name = "Revert Premature Long Press",
    description = "When the keyboard lags, a key's long press can fire even though you lifted your " +
        "finger in time. This turns on Gboard's own check for that, which types the key you " +
        "tapped instead of its long-press symbol. There is nothing to see the rest of the time. " +
        "Off by default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        forceFlagsOn(
            "revert_premature_long_press",
        )
    }
}

/**
 * `enable_invisible_floating_resizing` — `FloatingModeController->activate` (`Lpsg;`) opens the
 * resize view with its handles hidden and reopens it after every rebuild, so the edges stay live
 * for as long as the keyboard floats. `Lpty;->Z` hides the toolbar's `keyboard_resize` button
 * meanwhile, since there is no mode left to enter.
 *
 * Its zero is hoisted from `enable_auto_float_keyboard_in_landscape`, hence `isolating`.
 */
@Suppress("unused")
val floatingKeyboardEdgeResizePatch = bytecodePatch(
    name = "Floating Keyboard Edge Resize",
    description = "Lets you resize the floating keyboard by dragging its edges at any time, " +
        "without opening Gboard's resize mode first. The edges carry no handles, and the Resize " +
        "toolbar button is hidden while the keyboard floats. Off by default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        forceFlagsOn(
            "enable_invisible_floating_resizing",
            isolating = setOf(
                "enable_invisible_floating_resizing",
            ),
        )
    }
}

/**
 * Two flags, because the one the feature is named after does nothing alone.
 * `enable_plain_text_chip_for_quick_paste` adds the second chip in `AutoPasteSuggestionHelper`
 * (`Lfqz;->b`), but only for clips `Lfqz;->y` accepts, and that answers no to everything until
 * `enable_system_clipboard_direct_paste_for_quick_paste` is on. The chip flag by itself would apply
 * cleanly, pass every lane and change nothing.
 *
 * The companion is the other half of the feature rather than a side effect: it makes the ordinary
 * chip paste through the system clipboard (`android.R.id.paste`), which keeps formatting and so is
 * what gives a plain text chip a reason to exist. Neither applies while the device is locked.
 *
 * Both read a zero hoisted from `enable_clip_item_consumers`, hence `isolating`.
 */
@Suppress("unused")
val plainTextPasteChipPatch = bytecodePatch(
    name = "Plain Text Paste Chip",
    description = "Adds a second paste chip for text you just copied. The first pastes through the " +
        "system clipboard and keeps the formatting; the second pastes the same text as plain " +
        "text. Off by default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        forceFlagsOn(
            "enable_system_clipboard_direct_paste_for_quick_paste",
            "enable_plain_text_chip_for_quick_paste",
            isolating = setOf(
                "enable_system_clipboard_direct_paste_for_quick_paste",
                "enable_plain_text_chip_for_quick_paste",
            ),
        )
    }
}

/**
 * `enable_clipboard_pk_floating_chip` — `Lkik;->f` decides which proactive suggestions may appear
 * in the floating candidate view. For the clipboard it says yes to a stylus and, without this flag,
 * no to a physical keyboard. With it, the answer follows Gboard's physical-keyboard toolbar settings.
 *
 * Its zero is hoisted from `enable_auto_fill_pk_fallback_ui`, hence `isolating`. Hidden Features
 * isolates its own flag in the same `<clinit>`, and the two rewrites do not depend on order.
 */
@Suppress("unused")
val physicalKeyboardPasteChipPatch = bytecodePatch(
    name = "Physical Keyboard Paste Chip",
    description = "Offers the text you just copied as a floating paste chip while you type on a " +
        "physical keyboard; Gboard otherwise leaves it out there. Does nothing for the on-screen " +
        "keyboard. Off by default.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        forceFlagsOn(
            "enable_clipboard_pk_floating_chip",
            isolating = setOf(
                "enable_clipboard_pk_floating_chip",
            ),
        )
    }
}
