package it.micheledg.materialious.network

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A freshly made short-lived code: [expiresAtMillis] is when it stops working. */
class Minted<T>(val value: T, val expiresAtMillis: Long)

/**
 * Keeps a short-lived code on screen: mints one, waits until it runs out, mints the next, with no action from the person
 * looking at it. The same rules as the web client's `qr/renewal.ts`: it pauses while nobody is looking ([hidden]) and
 * resumes on [wake]; a failed mint is retried after [baseBackoffMs], doubling up to [maxBackoffMs]; a new code is never
 * made sooner than [minLifeMs] after the last, whatever the clocks say.
 */
class CodeRenewal<T>(
    private val scope: CoroutineScope,
    private val mint: suspend () -> Minted<T>?,
    /** A new code is ready to show. */
    private val onCode: (Minted<T>) -> Unit,
    /** A code that arrived after [stop] or [renewNow]; it was never shown. */
    private val onDiscard: (Minted<T>) -> Unit = {},
    /** Minting failed; [attempt] counts consecutive failures from 1. */
    private val onFail: (attempt: Int) -> Unit = {},
    private val hidden: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
    private val baseBackoffMs: Long = 2_000,
    private val maxBackoffMs: Long = 60_000,
    /** Mint this long before the code runs out, so there is no gap on screen. */
    private val leadMs: Long = 0,
    private val minLifeMs: Long = 10_000,
) {
    private val lock = Any()
    private var timer: Job? = null
    private var stopped = false
    private var waiting = false
    private var minting = false
    private var failures = 0
    private var generation = 0

    fun start() = run()

    fun stop() = synchronized(lock) {
        stopped = true
        timer?.cancel()
        timer = null
    }

    /** The screen is visible again. */
    fun wake() {
        val go = synchronized(lock) { !stopped && waiting }
        if (go) run()
    }

    /** Throw the current code away and mint another now. */
    fun renewNow() {
        synchronized(lock) {
            if (stopped) return
            timer?.cancel()
            timer = null
            // A mint already in flight is superseded by the one started here.
            generation += 1
            minting = false
        }
        run()
    }

    private fun schedule(delayMs: Long) {
        synchronized(lock) {
            if (stopped) return
            timer?.cancel()
            timer = scope.launch {
                delay(max(0, delayMs))
                run()
            }
        }
    }

    private fun run() {
        val mine: Int
        synchronized(lock) {
            timer = null
            if (stopped || minting) return
            if (hidden()) { waiting = true; return }
            waiting = false
            minting = true
            mine = ++generation
        }
        scope.launch {
            val minted = try {
                mint()
            } catch (e: CancellationException) {
                synchronized(lock) { if (mine == generation) minting = false }
                throw e
            } catch (e: Exception) {
                null
            }
            val live = synchronized(lock) {
                if (mine == generation) minting = false
                !stopped && mine == generation
            }
            if (!live) { minted?.let(onDiscard); return@launch }
            if (minted == null) {
                val attempt = synchronized(lock) { ++failures }
                onFail(attempt)
                schedule(min(maxBackoffMs, (baseBackoffMs * 2.0.pow(attempt - 1)).toLong()))
                return@launch
            }
            synchronized(lock) { failures = 0 }
            onCode(minted)
            // Never sooner than the floor: a clock far ahead of the server's must not turn into a request per second.
            schedule(max(minLifeMs, minted.expiresAtMillis - now() - leadMs))
        }
    }

    companion object {
        /** Whole seconds left until [expiresAtMillis], never negative. */
        fun secondsLeft(expiresAtMillis: Long, now: Long): Int = max(0L, Math.ceil((expiresAtMillis - now) / 1000.0).toLong()).toInt()

        /** `4:07` */
        fun clock(seconds: Int): String {
            val s = max(0, seconds)
            return "${s / 60}:${if (s % 60 < 10) "0" else ""}${s % 60}"
        }
    }
}
