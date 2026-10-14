package cgc.cgc.module.impl.dungeon

import cgc.cgc.runtime.InputBlocker

/**
 * "Cancel Inputs" for the leap modules: holds a leap back for [DELAY_TICKS] client ticks while
 * movement and mouse input are blocked. The input block gives up after [TIMEOUT_MS] on its own.
 */
class LeapInputDelay {
	private var pending: (() -> Unit)? = null
	private var ticksLeft = 0

	val isPending: Boolean
		get() = pending != null

	fun schedule(leap: () -> Unit) {
		pending = leap
		ticksLeft = DELAY_TICKS
		InputBlocker.block(TIMEOUT_MS)
	}

	/** Call once per client tick, before anything that could schedule a new leap. */
	fun tick() {
		val leap = pending ?: return
		if (--ticksLeft > 0) return

		pending = null
		InputBlocker.release()
		leap()
	}

	fun clear() {
		if (pending == null) return
		pending = null
		InputBlocker.release()
	}

	companion object {
		const val DELAY_TICKS = 2
		const val TIMEOUT_MS = 250L
	}
}
