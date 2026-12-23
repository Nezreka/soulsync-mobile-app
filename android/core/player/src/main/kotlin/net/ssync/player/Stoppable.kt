package net.ssync.player

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [work] blocks its thread, so cancelling the job it's in doesn't end it: it
 * runs on, unseen, until it's done. here the cancel calls [stop] right away,
 * which makes [work] give up.
 */
internal suspend fun <T> stoppable(stop: () -> Unit, work: () -> T): T = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { stop() }
    runCatching(work).fold({ waiting.resume(it) }, { waiting.resumeWithException(it) })
}
