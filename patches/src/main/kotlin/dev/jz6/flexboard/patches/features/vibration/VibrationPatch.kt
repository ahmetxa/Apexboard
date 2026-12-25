package dev.jz6.flexboard.patches.features.vibration

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import dev.jz6.flexboard.patches.shared.Constants.COMPATIBILITY_GBOARD
import dev.jz6.flexboard.patches.shared.basePatch
import dev.jz6.flexboard.patches.shared.callsMethod
import dev.jz6.flexboard.patches.shared.fieldDescriptor
import dev.jz6.flexboard.patches.shared.opcodeName
import dev.jz6.flexboard.patches.shared.overwriteWithConstantReturn

/**
 * Makes Gboard's own vibration strength slider appear and work on every device.
 *
 * On stock Android (Pixels), Gboard strips the slider and the "Vibrate on keypress" toggle from
 * its settings screen and defers to the system haptic settings page — the "Keyboard vibration"
 * gear link is all that survives. On Samsung (and other OEMs that don't answer the haptic-settings
 * Intent Gboard probes for), Gboard keeps its own slider and the value flows to the vibrator.
 *
 * The split is driven by server-side Phenotype flags rolled per-device, not by a code defect, and
 * one method decides it: **`Lpxq;->c(Context)I`**. The settings fragment and the key-release
 * dispatch both call it, its return picks which rows survive, and forcing it to **1** ("Gboard
 * owns vibration") is the whole patch.
 *
 * ## There was a second edit here, and it was the bug
 *
 * `Lpoj;->n()Z` was read as a suppression gate — "returns true to skip the vibrator" — and forced
 * to **false** to clear it. That is backwards in both halves. The method is
 * `isVibrationEnabled`, which its own `dump()` prints under exactly that label, and every caller
 * treats it that way: `d(View, I)V` and `e(View, I)V` both `if-eqz` straight past the vibration
 * when it is false, and `h()Z` returns it verbatim as availability. Forcing false did not clear a
 * gate, it turned the vibrator off — the slider appeared and moved and did nothing, on the device
 * this patch was written for.
 *
 * It never needed patching. `n()` is `d && (SDK >= 33 || g || l())`, and `d` is the user's
 * "vibrate on keypress" toggle, read from `Lqpn;->am(String, Z, Z)Z`. On a modern Pixel with the
 * toggle on, the SDK arm already returns true. Overriding it would also override the toggle.
 *
 * The anchor is a bare R8 letter and the build pin does not protect it — `Patcher` never reads
 * `compatiblePackages` — so the overwrite is gated on the *shape* of the method it is about to
 * destroy: if R8 recycles `Lpxq;` onto an unrelated class, the shape check fails the patch rather
 * than silently blanking someone else's method. See `docs/vibration.md`.
 */
@Suppress("unused")
val vibrationSliderPatch = bytecodePatch(
    name = "Vibration Slider Everywhere",
    description = "Forces Gboard to show its own vibration strength slider on every device, " +
        "rather than deferring to the system haptic settings page, so the strength is adjustable " +
        "instead of being fixed by whichever rollout the device landed in.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(basePatch)

    execute {
        val mode = vibrationModeFingerprint().method
        val sdkGate = vibrationModeSdkGateFingerprint().method
        mode.assertModeSelectorShape(sdkGate)
        mode.overwriteWithConstantReturn(1, "$VIBRATION_MODE_CLASS->c(Context)I")
    }
}

/** `Landroid/os/Build$VERSION;->SDK_INT:I`, which the mode selector's SDK gate branches on. */
private const val SDK_INT = "Landroid/os/Build\$VERSION;->SDK_INT:I"

/** `Lpxq;->d(Context)Z`, extracted from the mode selector in 18.8.4 to hold the SDK_INT check. */
private const val SDK_GATE = "$VIBRATION_MODE_CLASS->d(Landroid/content/Context;)Z"

/**
 * The mode selector calls its SDK gate once (which reads `SDK_INT` once), has at least one return,
 * and loads its three mode literals 1/2/3. These checks are a shape veto, not a full proof of every
 * return path.
 */
private fun MutableMethod.assertModeSelectorShape(sdkGate: MutableMethod) {
    val body = implementation?.instructions?.toList()
        ?: error("$VIBRATION_MODE_CLASS->c(Context)I has no implementation")

    val gateBody = sdkGate.implementation?.instructions?.toList()
        ?: error("$SDK_GATE has no implementation")
    val gateCalls = body.count { it.callsMethod(SDK_GATE) }
    check(gateCalls == 1) {
        "$VIBRATION_MODE_CLASS->c(Context)I calls $SDK_GATE $gateCalls times, expected 1 — this is " +
            "not the mode selector, so refusing to blank it"
    }
    val sdkReads = gateBody.count { it.opcodeName().startsWith("SGET") && it.fieldDescriptor() == SDK_INT }
    check(sdkReads == 1) {
        "$SDK_GATE reads SDK_INT $sdkReads times, expected 1 — this is " +
            "not the mode selector's SDK gate, so refusing to blank it"
    }

    // R8 merges the mode returns into a single `return` reached by gotos, so the return
    // count says nothing about the modes; the three literal loads below are what identify them.
    val returns = body.count { it.opcodeName().startsWith("RETURN") }
    check(returns >= 1) {
        "$VIBRATION_MODE_CLASS->c(Context)I has no return at all, so refusing to blank it"
    }
    val modes = body.filter { it.opcodeName() == "CONST_4" || it.opcodeName() == "CONST_16" }
        .mapNotNull { (it as? NarrowLiteralInstruction)?.narrowLiteral }
        .toSet()
    check((1..3).all { it in modes }) {
        "$VIBRATION_MODE_CLASS->c(Context)I no longer loads the three expected mode values: $modes"
    }
}
