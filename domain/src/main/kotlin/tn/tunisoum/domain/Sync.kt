package tn.tunisoum.domain

enum class SyncOutcome { CONFIRMED, RETRY, REJECTED, SIGN_IN_REQUIRED, SERVER_NOT_CONFIGURED }
enum class SyncOpType { PUBLISH, PAUSE, DELETE }

/** Une opération n'est retirée de la file qu'après confirmation du serveur. */
object SyncPolicy {
    /** Clé stable : la même version d'une annonce n'occupe qu'une place dans la file. */
    fun key(type: SyncOpType, entityId: String, version: Long) = if (type == SyncOpType.PUBLISH) "$entityId:$version" else "$entityId:$type"

    /** Un conflit (409) est un refus à expliquer, jamais une réussite. */
    fun fromHttp(code: Int): SyncOutcome = when (code) {
        in 200..299 -> SyncOutcome.CONFIRMED
        401 -> SyncOutcome.SIGN_IN_REQUIRED
        408, 425, 429, in 500..599 -> SyncOutcome.RETRY
        else -> SyncOutcome.REJECTED
    }

    fun status(moderation: Moderation, paused: Boolean): ListingStatus = when {
        moderation == Moderation.REJECTED -> ListingStatus.REJECTED; paused -> ListingStatus.PAUSED
        moderation == Moderation.PENDING -> ListingStatus.REVIEW; else -> ListingStatus.SYNCED
    }
}
