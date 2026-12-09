package net.ssync.pairing

/**
 * how the pairing screens fit the room they have. the screens were one tall
 * centred stack (~600 dp) that clipped on short landscape handhelds (an AYN
 * Odin 3 Portal: ~380 dp tall), hiding the code fields and the button.
 * kept pure so the rule is unit tested (PairingLayoutTest).
 */
data class PairingSizes(
    /** logo and steps on the left, the card on the right (short, wide screens) */
    val sideBySide: Boolean,
    /** the card's smaller paddings, title and gaps */
    val compact: Boolean,
    /** logo size in dp */
    val logoDp: Int,
    /** the gap between the header and the card, in dp */
    val gapDp: Int,
    /** the screen's own padding, in dp */
    val padDp: Int,
)

object PairingLayout {
    fun of(widthDp: Float, heightDp: Float, profilePick: Boolean, isTv: Boolean): PairingSizes {
        val short = heightDp < 520f
        val shortish = heightDp < 680f
        val wide = widthDp >= 600f && widthDp >= heightDp * 1.3f
        // short and wide (landscape handhelds, phones on their side, every tv at
        // 960x540 dp): logo + steps on the left, the card beside it. the profile
        // grid wants the full width, so that step stays stacked and scrolls
        if (wide && shortish && !profilePick) {
            return PairingSizes(sideBySide = true, compact = true, logoDp = 72, gapDp = 12, padDp = if (isTv) 24 else 16)
        }
        if (isTv) return PairingSizes(false, false, if (profilePick) 82 else 94, 22, 24)
        return when {
            short -> PairingSizes(false, true, 52, 10, 16)
            shortish -> PairingSizes(false, true, 68, 14, 20)
            else -> PairingSizes(false, false, if (profilePick) 82 else 94, 22, 24)
        }
    }
}
