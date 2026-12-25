package dev.jz6.flexboard.patches.shared

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload

/**
 * Replaces a method body with `const/4 v0, <value>` / `return v0`.
 *
 * The tail is left in place and becomes unreachable, which is fine, but only under conditions the
 * caller cannot eyeball: nothing may branch back into the two instructions being replaced, no try
 * block may cover them, and `v0` has to exist. Asserting them means a build where they stop being
 * true fails loudly rather than emitting a method the verifier rejects.
 *
 * It proves nothing about *which* method this is. The caller has to have established that from what
 * the method does, because blanking the wrong one applies cleanly.
 */
internal fun MutableMethod.overwriteWithConstantReturn(value: Int, what: String) {
    check(value in 0..7) { "$what: const/4 encodes 4-bit signed; $value is out of the 0..7 used here" }

    val implementation = implementation ?: error("$what has no implementation to overwrite")
    check(implementation.registerCount >= 1) {
        "$what declares ${implementation.registerCount} registers, so v0 is not addressable"
    }
    check(implementation.tryBlocks.isEmpty()) {
        "$what has ${implementation.tryBlocks.size} try block(s); replacing its head would leave " +
            "a handler range covering instructions that no longer exist"
    }

    val body = implementation.instructions.toList()
    check(body.size >= 2) { "$what has ${body.size} instruction(s); the overwrite needs 2" }

    // Code addresses are in 16-bit units, and a branch offset is relative to its own address.
    val addresses = body.codeAddresses()
    val firstSurviving = if (body.size > 2) addresses[2] else body.sumOf { it.codeUnits }

    body.forEachIndexed { index, instruction ->
        check(instruction !is SwitchPayload) {
            "$what contains a switch payload, whose targets this overwrite does not verify"
        }
        if (instruction !is OffsetInstruction) return@forEachIndexed
        val target = addresses[index] + instruction.codeOffset
        check(target >= firstSurviving) {
            "$what branches to code address $target, which is inside the two instructions being " +
                "replaced — the overwrite would leave an invalid branch target"
        }
    }

    replaceInstruction(0, "const/4 v0, 0x$value")
    replaceInstruction(1, "return v0")
}
