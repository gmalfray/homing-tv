package io.github.gmalfray.homing.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Remarque quand l'accueil reste figé, et ce qui l'occupait à ce moment-là : Android n'en garde rien en dessous de
 * cinq secondes. La Freebox s'est figée six secondes à l'allumage le 29/12/2026 sans qu'on puisse dire pourquoi.
 *
 * [ping] fait exécuter un bloc par le fil surveillé, [stack] rend ce que fait ce fil, [report] inscrit la remarque.
 */
class StallWatch(
    private val ping: (Runnable) -> Unit,
    private val stack: () -> Array<StackTraceElement>,
    private val report: (String) -> Unit,
    private val stallMs: Long = STALL_MS,
    private val everyMs: Long = EVERY_MS,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {
    private var watcher: Thread? = null

    @Synchronized
    fun start() {
        if (watcher != null) return
        watcher = thread(name = "homing-stall", isDaemon = true) {
            try {
                while (true) { check(); Thread.sleep(everyMs) }
            } catch (_: InterruptedException) {
                // Accueil quitté.
            }
        }
    }

    @Synchronized
    fun stop() {
        watcher?.interrupt()
        watcher = null
    }

    /** Un contrôle : ne rend la main qu'une fois le fil surveillé revenu. */
    internal fun check() {
        val answered = CountDownLatch(1)
        val asked = clock()
        ping { answered.countDown() }
        if (answered.await(stallMs, TimeUnit.MILLISECONDS)) return
        val busy = describe(stack())
        try {
            answered.await()
        } finally {
            // Même si l'accueil est quitté entre-temps : c'est souvent la suite d'un gel.
            report("accueil figé au moins ${clock() - asked} ms : $busy")
        }
    }

    companion object {
        const val STALL_MS = 1_500L
        const val EVERY_MS = 1_000L
        private const val FRAMES = 12

        internal fun describe(stack: Array<StackTraceElement>): String =
            stack.take(FRAMES).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }.ifEmpty { "pile vide" }

        fun ofMainThread(report: (String) -> Unit): StallWatch {
            val main = Looper.getMainLooper()
            val handler = Handler(main)
            return StallWatch({ handler.post(it) }, { main.thread.stackTrace }, report)
        }
    }
}
