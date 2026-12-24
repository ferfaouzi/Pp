package tn.tunisoum.domain

enum class SyncOutcome { CONFIRMED, RETRY, REJECTED, SERVER_NOT_CONFIGURED }

/** Une opération n'est retirée de la file qu'après confirmation du serveur. */
object SyncPolicy {
    const val MAX_ATTEMPTS = 8

    /** Clé d'idempotence stable : renvoyer la même version ne crée pas de doublon côté serveur. */
    fun idempotencyKey(entityId: String, version: Long) = "$entityId:$version"

    fun fromHttp(code: Int): SyncOutcome = when (code) {
        in 200..299, 409 -> SyncOutcome.CONFIRMED
        408, 425, 429, in 500..599 -> SyncOutcome.RETRY
        else -> SyncOutcome.REJECTED
    }

    fun statusAfter(outcome: SyncOutcome): ListingStatus =
        if (outcome == SyncOutcome.CONFIRMED) ListingStatus.SYNCED else ListingStatus.QUEUED
}
