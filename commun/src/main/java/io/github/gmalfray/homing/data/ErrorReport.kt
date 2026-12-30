package io.github.gmalfray.homing.data

import kotlin.coroutines.cancellation.CancellationException

/**
 * Point d'entrée du journal des erreurs rattrapées, accessible depuis la couche données comme depuis
 * les écrans. Branché au démarrage de l'app ; sans journal (tests unitaires), les erreurs sont ignorées.
 */
object ErrorReport {
    @Volatile var log: CrashLog? = null

    /** Inscrit l'erreur, sauf une annulation de coroutine (écran quitté), qui n'est pas une panne. */
    fun note(source: String, error: Throwable) {
        if (error is CancellationException) return
        runCatching { log?.note(source, error) }
    }
}

/**
 * Inscrit l'échec dans le journal des erreurs puis rend le résultat tel quel : la suite (valeur de
 * repli, message à l'écran) ne change pas, mais l'erreur laisse une trace consultable dans les Réglages.
 */
fun <T> Result<T>.reported(source: String): Result<T> {
    exceptionOrNull()?.let { ErrorReport.note(source, it) }
    return this
}
