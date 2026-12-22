package net.ssync.network

import android.content.Context

/** what amazon says to look for: every fire tv stick, cube and set has it, a fire tablet doesn't */
const val FIRE_TV_FEATURE = "amazon.hardware.fire_tv"

@Volatile private var known: Boolean? = null

/**
 * an amazon fire tv: a tv like any other here, plus the few things only it
 * needs. nothing behind this runs on a shield, another android tv or a phone.
 */
fun Context.isFireTv(): Boolean =
    known ?: packageManager.hasSystemFeature(FIRE_TV_FEATURE).also { known = it }
