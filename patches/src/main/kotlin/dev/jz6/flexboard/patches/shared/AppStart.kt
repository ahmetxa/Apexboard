package dev.jz6.flexboard.patches.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags

/**
 * Handing a `Context` to the extension at Gboard's Application start.
 *
 * Two settings patches need an early preference Context, and the opt-in crash reporter installs
 * its recorder at the same point. `LatinApp.applyPreferenceValues` is reached from the base
 * application's `onCreate` before any keyboard is built.
 *
 * ## Two methods answer to that name, and one of them never runs
 *
 * The base application (`AppBase`, `Lnfo;` in 18.8.4) declares `applyPreferenceValues` and
 * `LatinApp` (`Leuw;`) overrides it **without calling up**. Both are `d(Lqzo;)V`, and until 18.0.3
 * the choice was easy, because `LatinApp` kept its real name. Once R8 took that away, the 18.6.3
 * port put the hook on the base's copy and the 18.8.4 port carried it along. It applied, every pin
 * passed, `verify` was clean, and from 2.5.3 on nothing hooked here ran: glide typing stayed on
 * underneath Swipe Left to Delete, and Suggested Settings suggested nothing.
 *
 * So the method is found by the trace section it opens, which names the class R8 renamed, and
 * [callAtAppStart] insists that it is `final`. An override nobody can override again is the one the
 * application runs.
 *
 * ## Why a `Context` and not the store
 *
 * The method's parameter is Gboard's own preference store, and reaching for it is the obvious move.
 * It is also the wrong one. Writing a preference through that store means resolving a setter on an
 * obfuscated class, and reading one means picking the right method from same-signature siblings —
 * `Lqzo;` has two `(String, I)I` getters, one of which parses the value as text, and its id-keyed
 * `contains` has a sibling that answers "is it currently true?" instead of "has it ever been set?".
 * Each of those is a silently-wrong failure waiting for a letter to move.
 *
 * None of it is necessary. A Gboard preference key is just a string resource's value — its store
 * resolves an id through `PreferenceKeyCache`, which is `Resources.getString` behind a map — and
 * the file is an ordinary `SharedPreferences`, which the extension already opens to store what the
 * settings screen writes. So the patch hands over `p0`, the `LatinApp` itself, and everything else
 * happens in Java against framework APIs that cannot be renamed.
 *
 * That leaves exactly one Gboard-shaped assumption per caller — this method's shape — instead of
 * one per accessor.
 *
 * ## The insertion
 *
 * `p0` is `this`, an `Application` and so a `Context`. With `registerCount` 3 and two parameter
 * words it lands in v1, inside the four-bit field a `35c` invoke encodes; emitting a `pN` an
 * invoke cannot address is what produced an unappliable bundle once before, which is why
 * [callAtAppStart] checks rather than assumes. See `docs/register-encoding.md`.
 *
 * **No register is written.** The insertion reads a parameter and calls a static, so it needs no
 * liveness proof, and the three callers cannot interact whatever order they apply in.
 */
fun applyPreferenceValuesFingerprint() = Fingerprint(
    parameters = listOf(PREFERENCE_STORE_TYPE),
    returnType = "V",
    strings = listOf(APPLY_PREFERENCES),
)

/**
 * Emits `invoke-static { p0 }, [descriptor]` at the head of Gboard's Application start.
 *
 * Call as `applyPreferenceValuesFingerprint().method.callAtAppStart(…)` from inside `execute`, where
 * resolving the fingerprint has a patch context to do it with.
 */
internal fun MutableMethod.callAtAppStart(descriptor: String) {
    val registerCount = assertRegisterCount(
        APPLY_PREFERENCES_REGISTER_COUNT,
        APPLY_PREFERENCES,
    )
    check(parameterTypes.map(Any::toString) == listOf(PREFERENCE_STORE_TYPE)) {
        "$APPLY_PREFERENCES takes $parameterTypes, expected a single $PREFERENCE_STORE_TYPE — p0 " +
            "is only known to be a Context because of what this method's signature says"
    }
    check(!AccessFlags.STATIC.isSet(accessFlags)) {
        "$APPLY_PREFERENCES became static; p0 would be the store, not an Application Context"
    }
    check(AccessFlags.FINAL.isSet(accessFlags)) {
        "$APPLY_PREFERENCES (${toDescriptor()}) can be overridden, so a subclass may be what the " +
            "application runs — a call spliced in here would apply cleanly and never happen"
    }

    val receiver = registerCount - APPLY_PREFERENCES_PARAMETER_WORDS
    check(receiver < PACKED_INVOKE_REGISTER_LIMIT) {
        "p0 of $APPLY_PREFERENCES is v$receiver, which a 35c invoke cannot address; the argument " +
            "would have to be copied out with move-object/from16 first"
    }

    addInstructions(0, "invoke-static { p0 }, $descriptor")
}

/** The trace section Gboard opens on entry. `AppBase.applyPreferenceValues` is the overridden one. */
private const val APPLY_PREFERENCES = "LatinApp.applyPreferenceValues"

internal const val PREFERENCE_STORE_TYPE = "Lqzo;"

private const val APPLY_PREFERENCES_REGISTER_COUNT = 3

/** `this` plus the store. */
private const val APPLY_PREFERENCES_PARAMETER_WORDS = 2
