package tn.tunisoum.domain

import org.junit.Assert.*
import org.junit.Test

class OrdersRiskTest {
    @Test fun ordersOnlyMoveForwardByTheRightPerson() {
        assertEquals(listOf(OrderAction.CONFIRM, OrderAction.CANCEL), OrderEngine.allowed(OrderStatus.PLACED, Party.SELLER)); assertEquals(listOf(OrderAction.CANCEL), OrderEngine.allowed(OrderStatus.PLACED, Party.BUYER))
        assertEquals(listOf(OrderAction.RECEIVE, OrderAction.DISPUTE), OrderEngine.allowed(OrderStatus.SHIPPED, Party.BUYER)); assertEquals(listOf(OrderAction.DISPUTE), OrderEngine.allowed(OrderStatus.SHIPPED, Party.SELLER))
        listOf(OrderStatus.RECEIVED, OrderStatus.CANCELLED, OrderStatus.DISPUTED).forEach { s -> Party.entries.forEach { assertTrue(OrderEngine.allowed(s, it).isEmpty()) } }
    }
    private fun signals(t: String, d: String = "") = RiskChecker.signals(Listing("1", title = t, description = d))
    @Test fun riskSignalsExplainThemselves() {
        assertEquals(setOf(RiskChecker.Signal.ADVANCE_PAYMENT), signals("Tracteur", "Paiement à l’avance obligatoire")); assertEquals(setOf(RiskChecker.Signal.PIRACY), signals("Abonnement IPTV 12 mois"))
        assertEquals(setOf(RiskChecker.Signal.OUTSIDE_LINK), signals("Voir", "https://bit.ly/x")); assertEquals(setOf(RiskChecker.Signal.PHONE_IN_TEXT), signals("Appelez le 98 123 456"))
        assertTrue(signals("Récepteur Android TV", "Référence 8536-2027, 2 200 W, cassette et crackers").isEmpty())
    }
}
