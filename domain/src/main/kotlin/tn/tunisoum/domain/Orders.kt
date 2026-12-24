package tn.tunisoum.domain

/** PLACED : demandée par l'acheteur. CONFIRMED : validée par le vendeur. Aucun de ces états ne signifie « payée ». */
enum class OrderStatus { PLACED, CONFIRMED, SHIPPED, RECEIVED, CANCELLED, DISPUTED;
    val isOpen get() = this == PLACED || this == CONFIRMED || this == SHIPPED || this == DISPUTED }
enum class OrderAction { CONFIRM, SHIP, RECEIVE, CANCEL, DISPUTE }

object OrderEngine {
    /** Null si l'action n'est pas permise à cette personne dans cet état. */
    fun next(status: OrderStatus, action: OrderAction, by: Party): OrderStatus? = when (action) {
        OrderAction.CONFIRM -> OrderStatus.CONFIRMED.takeIf { status == OrderStatus.PLACED && by == Party.SELLER }
        OrderAction.SHIP -> OrderStatus.SHIPPED.takeIf { status == OrderStatus.CONFIRMED && by == Party.SELLER }
        OrderAction.RECEIVE -> OrderStatus.RECEIVED.takeIf { (status == OrderStatus.CONFIRMED || status == OrderStatus.SHIPPED) && by == Party.BUYER }
        // Une fois expédiée, une commande ne s'annule plus : elle se reçoit ou se conteste.
        OrderAction.CANCEL -> OrderStatus.CANCELLED.takeIf { status == OrderStatus.PLACED || status == OrderStatus.CONFIRMED }
        OrderAction.DISPUTE -> OrderStatus.DISPUTED.takeIf { status == OrderStatus.CONFIRMED || status == OrderStatus.SHIPPED }
    }
    fun allowed(status: OrderStatus, by: Party): List<OrderAction> = OrderAction.entries.filter { next(status, it, by) != null }
}

/**
 * Signaux d'arnaque simples et explicables. Ils ne rejettent jamais une annonce : ils la font vérifier par une personne.
 */
object RiskChecker {
    enum class Signal { ADVANCE_PAYMENT, OUTSIDE_LINK, PIRACY, PHONE_IN_TEXT }
    // Écrits déjà normalisés (sans accents ni hamza). Mots entiers seulement : « crackers » n'est pas « cracké ».
    private val advance = listOf("western union", "moneygram", "avance obligatoire", "payer d avance", "paiement a l avance", "mandat cash", "envoyez l argent", "تسبقه قبل", "ابعث الفلوس", "حول الفلوس", "pay in advance", "send money")
    private val piracy = listOf("iptv 12 mois", "abonnement iptv", "iptv premium", "cracke", "crackee", "crack", "sharing", "cardsharing", "fausse carte", "اشتراك iptv", "faux billet", "faux billets", "faux diplome", "faux diplomes")

    fun signals(l: Listing): Set<Signal> {
        val raw = "${l.title}\n${l.description}"; val text = " " + TextNormalizer.normalize(raw) + " "
        return buildSet {
            if (advance.any { " $it " in text }) add(Signal.ADVANCE_PAYMENT)
            if (piracy.any { " $it " in text }) add(Signal.PIRACY)
            if (Regex("""https?://|www\.|bit\.ly|t\.me/""", RegexOption.IGNORE_CASE).containsMatchIn(raw)) add(Signal.OUTSIDE_LINK)
            if (Regex("""(?<!\d)(?:\+?216[ .-]?)?[234579]\d(?:[ .-]?\d{3}){2}(?!\d)""").containsMatchIn(raw)) add(Signal.PHONE_IN_TEXT)
        }
    }
}
