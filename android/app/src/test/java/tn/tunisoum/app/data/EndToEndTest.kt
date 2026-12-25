package tn.tunisoum.app.data

import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import tn.tunisoum.app.data.TestServer.failed
import tn.tunisoum.app.data.TestServer.ok
import org.junit.runner.RunWith
import tn.tunisoum.domain.*
import java.net.URI
import kotlin.concurrent.thread

/**
 * Le code de l'application face à un vrai Supabase (PostgreSQL, comptes, stockage, temps réel), sur plusieurs « téléphones » séparés.
 * Un relais réseau coupe la connexion ou perd les réponses comme le ferait un mauvais réseau mobile.
 */
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
    companion object { @BeforeClass @JvmStatic fun start() = TestServer.start(); @AfterClass @JvmStatic fun stop() = TestServer.stop() }
    @Before fun setUp() { WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext()) }
    @After fun tearDown() = TestServer.reset()

    @Test fun listingWrittenOfflineReachesAnotherPhoneWithItsPhotos() = runBlocking {
        val a = Phone(); a.relay.net = Net.DOWN; val l = a.draft("Pompe Hydrafix").copy(media = listOf(a.photo(Color.RED), a.photo(Color.BLUE))); a.listings.publish(l)
        assertEquals(SyncOutcome.SIGN_IN_REQUIRED, a.engine.push()); a.relay.net = Net.UP; a.login(); a.relay.net = Net.DOWN
        assertEquals(SyncOutcome.RETRY, a.engine.push()); assertEquals(ListingStatus.QUEUED, a.listings.get(l.id)!!.status); a.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); assertEquals(ListingStatus.SYNCED, a.listings.get(l.id)!!.status)

        val b = Phone(); val seen = b.find("hydrafix").single(); assertEquals(l.id, seen.id); assertEquals(2, seen.media.size); assertEquals("le numéro n'est pas public", "", seen.phone)
        assertTrue(URI(seen.media[0].thumb).toURL().readBytes().size > 500)
        b.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(b.listings.search(SearchFilter("hydrafix")))); assertEquals("hors connexion, l'annonce reste lisible", 1, b.listings.visible.first().size); b.relay.net = Net.UP

        assertEquals(Outcome.SIGNED_OUT, failed(b.listings.contact(l.id))); b.login(); assertEquals("+21620123456", ok(b.listings.contact(l.id)).phone)
        a.publish(a.listings.get(l.id)!!.copy(title = "Pompe Hydrafix révisée")); ok(b.listings.refresh(l.id)); assertEquals("Pompe Hydrafix révisée", b.listings.get(l.id)!!.title)
        b.listings.toggleFavorite(seen); a.listings.delete(a.listings.get(l.id)!!); assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); assertEquals("not_found", failed(b.listings.refresh(l.id)))
        assertTrue(b.listings.visible.first().isEmpty()); assertEquals("un favori retiré reste visible dans les favoris", 1, b.listings.favoriteListings.first().size)
    }

    @Test fun lostAnswersNeverCreateDuplicates() = runBlocking {
        val a = Phone().login(); val b = Phone().login(); val l = a.draft("Tour Duplix").copy(media = listOf(a.photo(Color.GREEN))); a.listings.publish(l); a.relay.net = Net.LOSE_ANSWERS
        assertEquals(SyncOutcome.RETRY, a.engine.push()); assertEquals("sans réponse, rien n'est annoncé en ligne", ListingStatus.QUEUED, a.listings.get(l.id)!!.status); a.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); b.find("duplix").single()
        val c = ok(b.chat.open(l.id)); b.chat.send(c, "un"); b.chat.send(c, "deux"); b.relay.net = Net.LOSE_ANSWERS; assertEquals(SyncOutcome.RETRY, b.engine.push()); b.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, b.engine.push())
        ok(a.chat.pull()); assertEquals(listOf("un", "deux"), a.chat.messages(c).first().map { it.body })
        // Une suppression dont la réponse se perd aboutit aussi au nouvel essai.
        a.listings.delete(a.listings.get(l.id)!!); a.relay.net = Net.LOSE_ANSWERS; assertEquals(SyncOutcome.RETRY, a.engine.push()); a.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, a.engine.push())
    }

    @Test fun twoPhonesNegotiateOrderAndReview() = runBlocking {
        val seller = Phone().login(name = "Vendeuse"); val buyer = Phone().login(name = "Acheteur"); val l = seller.publish(seller.draft("Groupe Négofort", 1_000_000)); val seen = buyer.find("négofort").single()
        ok(seller.engine.events()); val id = ok(buyer.trade.start(seen, 10, 750_000, "Livraison ?")); assertEquals("already_negotiating", failed(buyer.trade.start(seen, 10, 700_000, "")))
        assertEquals(listOf(EventType.NEGOTIATION), ok(seller.engine.events()).map { it.type }); val s = seller.trade.observe(id).first()!!; assertEquals(Party.SELLER, s.negotiation.iAm); assertEquals("Acheteur", s.peerName); assertTrue(s.remote)
        ok(seller.trade.counter(s, Party.SELLER, 10, 850_000, "")); assertEquals("not_your_turn", failed(seller.trade.accept(seller.trade.observe(id).first()!!, Party.SELLER)))
        ok(buyer.engine.events()); val b = buyer.trade.observe(id).first()!!; assertEquals(850_000L, b.negotiation.last.unitMillimes); buyer.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(buyer.trade.accept(b, Party.BUYER))); assertEquals("un accord hors connexion n'est pas prétendu", NegotiationStatus.COUNTERED, buyer.trade.observe(id).first()!!.negotiation.status)
        buyer.relay.net = Net.UP; ok(buyer.trade.accept(b, Party.BUYER)); val o = ok(buyer.trade.order(id, OrderRequest(true, "12 rue de Sfax"))); assertEquals(o, buyer.trade.observe(id).first()!!.orderId)
        ok(seller.engine.events()); assertEquals(8_500_000L, seller.trade.orders.first().single().totalMillimes); ok(seller.trade.act(o, OrderAction.CONFIRM, "")); seller.engine.pullAll(); assertEquals("le stock du vendeur suit", 10, seller.listings.get(l.id)!!.quantity)
        ok(seller.trade.act(o, OrderAction.SHIP, "")); ok(buyer.engine.events()); ok(buyer.trade.act(o, OrderAction.RECEIVE, "")); val done = buyer.trade.orders.first().single(); ok(buyer.trade.review(done, 5, "Parfait")); assertTrue(buyer.trade.orders.first().single().reviewed)
        assertEquals(5.0, ok(buyer.account.seller(seen.sellerId)).rating!!, 0.0); assertEquals("Parfait", ok(buyer.account.reviews(seen.sellerId)).single().comment)
    }

    @Test fun chatWorksOfflineInOrderAndCanBeBlocked() = runBlocking {
        val a = Phone().login(name = "Vendeur"); val b = Phone().login(name = "Client"); val l = a.publish(a.draft("Scie Discutix")); b.find("discutix"); val c = ok(b.chat.open(l.id)); ok(a.engine.events())
        b.relay.net = Net.DOWN; b.chat.send(c, "Bonjour"); b.chat.send(c, "", b.photo(Color.MAGENTA)); b.chat.send(c, "Toujours disponible ?"); assertEquals(SyncOutcome.RETRY, b.engine.push()); assertEquals(3, b.chat.messages(c).first().count { it.state == MessageState.PENDING })
        b.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, b.engine.push()); assertTrue(b.chat.messages(c).first().all { it.state == MessageState.SENT })
        ok(a.engine.events()); val got = a.chat.messages(c).first(); assertEquals(listOf("Bonjour", "", "Toujours disponible ?"), got.map { it.body }); assertTrue(a.image(chatPhoto(a.relay.url, got[1].mediaId!!)).let { (code, size) -> code == 200 && size > 500 }); assertNotEquals("une autre personne ne lit pas cette photo", 200, Phone().login().let { x -> x.image(chatPhoto(x.relay.url, got[1].mediaId!!)).first })
        assertEquals(3, a.chat.conversations.first().single().unread); a.chat.markRead(c); assertEquals(0, a.chat.conversations.first().single().unread)
        // Le vendeur répond pendant que le client écrit : rien ne se perd, l'ordre est celui du serveur.
        a.chat.send(c, "Oui"); a.engine.push(); b.chat.send(c, "Merci"); b.engine.push(); ok(b.chat.pullMessages(c)); assertEquals(listOf("Bonjour", "", "Toujours disponible ?", "Oui", "Merci"), b.chat.messages(c).first().map { it.body })
        ok(a.account.block(a.chat.conversations.first().single().peerId, true)); b.chat.send(c, "encore"); b.engine.push(); val last = b.chat.messages(c).first().last(); assertEquals(MessageState.FAILED, last.state); assertEquals("blocked_user", last.error)
    }

    @Test fun expiredSessionRenewsItselfAndARevokedOneAsksToSignIn() = runBlocking {
        fun Phone.expire() = session.save(session.current!!.copy(access = session.current!!.access.dropLast(12) + "AAAAAAAAAAAA"))
        val a = Phone().login(); a.expire(); val old = a.session.current!!.access; ok(a.account.pull()); assertNotEquals(old, a.session.current!!.access)
        a.expire(); val r = (1..6).map { thread { runBlocking { ok(a.trade.pullOrders()) } } }; r.forEach { it.join() }; assertNotNull(a.session.current)
        a.expire(); a.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(a.account.pull())); assertFalse(a.backend.reachable.value); assertNotNull("une coupure ne déconnecte pas", a.session.current); a.relay.net = Net.UP; ok(a.account.pull()); assertTrue(a.backend.reachable.value)
        val other = Phone().login(a.email); ok(other.account.signOut(everywhere = true)); a.expire(); assertEquals(Outcome.SIGNED_OUT, failed(a.account.pull())); assertNull(a.session.current)
    }

    @Test fun forgottenPasswordIsReplacedWithTheCodeReceivedByMail() = runBlocking {
        val a = Phone().login(); val mail = a.email; ok(a.account.signOut(false)); ok(a.account.recover(mail)); val code = TestServer.mailCode(mail)
        assertEquals("otp_expired", failed(a.account.reset(mail, if (code == "000000") "111111" else "000000", "Nouveau2027"))); ok(a.account.reset(mail, code, "Nouveau2027")); assertEquals(mail, a.email)
        assertEquals("invalid_credentials", failed(Phone().account.signIn(mail, PASSWORD))); ok(Phone().account.signIn(mail, "Nouveau2027"))
        assertEquals("invalid_credentials", failed(a.account.changePassword("Faux12345", "Encore2027"))); ok(a.account.changePassword("Nouveau2027", "Encore2027")); ok(Phone().account.signIn(mail, "Encore2027"))
    }

    /** Le scénario demandé par la mission : 400 DT, puis 450 DT, puis accord, et le même état partout, même après un redémarrage. */
    @Test fun missionScenario400Then450ThenAgreementSurvivesARestart() = runBlocking {
        val a = Phone().login(name = "Vendeur A"); val b = Phone().login(name = "Acheteur B"); val l = a.publish(a.draft("Moteur électrique Scenarix", 500_000).copy(media = listOf(a.photo(Color.RED))))
        val seen = b.find("scenarix").single(); val id = ok(b.trade.start(seen, 1, 400_000, "")); ok(a.engine.events()); ok(a.trade.counter(a.trade.observe(id).first()!!, Party.SELLER, 1, 450_000, ""))
        ok(b.engine.events()); ok(b.trade.accept(b.trade.observe(id).first()!!, Party.BUYER)); ok(a.engine.events()); val na = a.trade.observe(id).first()!!.negotiation; val nb = b.trade.observe(id).first()!!.negotiation
        assertEquals(NegotiationStatus.ACCEPTED, na.status); assertEquals(na.status, nb.status); assertEquals(listOf(400_000L, 450_000L), na.offers.map { it.unitMillimes }); assertEquals(na.offers.map { it.unitMillimes }, nb.offers.map { it.unitMillimes })
        assertTrue("un accord n'est ni une commande ni un paiement", a.trade.orders.first().isEmpty() && b.trade.orders.first().isEmpty())
        val again = Phone().login(b.email); again.engine.pullAll(); assertEquals(NegotiationStatus.ACCEPTED, again.trade.observe(id).first()!!.negotiation.status); assertEquals(l.id, again.trade.observe(id).first()!!.negotiation.listingId)
    }

    @Test fun theSameListingChangedOnTwoPhonesAsksWhichVersionToKeep() = runBlocking {
        val a = Phone().login(); val l = a.publish(a.draft("Table Conflix")); val c = Phone().login(a.email); c.engine.pullAll()
        a.publish(a.listings.get(l.id)!!.copy(title = "Table Conflix de A")); c.listings.publish(c.listings.get(l.id)!!.copy(title = "Table Conflix de C")); c.engine.push()
        assertTrue(c.listings.refused.first()[l.id]!!.startsWith(SyncPolicy.CONFLICT)); assertEquals("Table Conflix de A", Phone().find("conflix").single().title)
        c.listings.keepMine(l.id); assertEquals(SyncOutcome.CONFIRMED, c.engine.push()); assertEquals("Table Conflix de C", Phone().find("conflix").single().title)
        a.listings.publish(a.listings.get(l.id)!!.copy(title = "Table Conflix encore A")); a.engine.push(); assertTrue(a.listings.refused.first().isNotEmpty()); ok(a.listings.takeServer(l.id)); assertEquals("Table Conflix de C", a.listings.get(l.id)!!.title); assertTrue(a.listings.refused.first().isEmpty()); assertEquals(0, a.listings.pendingSync.first())
    }

    @Test fun favoritesFollowTheAccount() = runBlocking {
        val a = Phone().login(); val l = a.publish(a.draft("Lampe Favorix")); val b = Phone().login(); val seen = b.find("favorix").single(); b.relay.net = Net.DOWN; b.listings.toggleFavorite(seen); assertEquals(1, b.listings.favoriteListings.first().size); b.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, b.engine.push())
        val b2 = Phone().login(b.email); b2.engine.pullAll(); assertEquals(l.id, b2.listings.favoriteListings.first().single().id); b2.listings.toggleFavorite(b2.listings.get(l.id)!!); b2.engine.push(); b.engine.pullAll(); assertTrue(b.listings.favoriteListings.first().isEmpty())
    }

    @Test fun aSignalArrivesLiveWithoutAsking() = runBlocking {
        val a = Phone().login(); val b = Phone().login(); val l = a.publish(a.draft("Radio Directix")); b.find("directix"); val c = ok(b.chat.open(l.id))
        val signals = kotlinx.coroutines.channels.Channel<Boolean>(kotlinx.coroutines.channels.Channel.UNLIMITED); val job = launch(Dispatchers.IO) { a.backend.signals().collect { signals.send(it) } }
        assertTrue("écoute active", withTimeout(20_000) { signals.receive() }); delay(1_000); while (signals.tryReceive().isSuccess) Unit
        b.chat.send(c, "En direct"); b.engine.push(); assertTrue(withTimeout(20_000) { signals.receive() }); job.cancel()
    }

    @Test fun aSuspendedAccountCanNoLongerActAndItsListingsDisappear() = runBlocking {
        val a = Phone().login(); a.publish(a.draft("Banc Suspendix")); assertEquals(1, Phone().find("suspendix").size)
        TestServer.sql("UPDATE public.profiles SET suspended = true WHERE id = '${a.session.current!!.userId}'"); assertTrue(Phone().find("suspendix").isEmpty())
        val l = a.draft("Banc Suspendix bis"); a.listings.publish(l); a.engine.push(); assertNotEquals("rien n'est annoncé en ligne", ListingStatus.SYNCED, a.listings.get(l.id)!!.status)
    }

    @Test fun newPhoneGetsTheListingsBackAndSignOutCleansUp() = runBlocking {
        val a = Phone().login(name = "Karim"); val number = a.email; val l = a.publish(a.draft("Four Restaurix").copy(media = listOf(a.photo(Color.CYAN)))); val draft = a.draft("Brouillon gardé"); a.listings.saveDraft(draft)
        val c = Phone().login(number); c.engine.pullAll(); val back = c.listings.get(l.id)!!; assertTrue(back.isMine); assertEquals(ListingStatus.SYNCED, back.status); assertTrue(back.media.single().hd.startsWith("http")); assertEquals("Karim", c.settings.current().profile.name)
        c.publish(back.copy(title = "Four Restaurix modifié")); a.engine.pullAll(); a.listings.get(l.id)!!.let { assertEquals("Four Restaurix modifié", it.title); assertEquals(1, it.media.size) }
        ok(a.account.signOut(false)); assertNull("l'annonce en ligne quitte ce téléphone", a.listings.get(l.id)); assertNotNull("le brouillon reste", a.listings.get(draft.id)); assertEquals(1, Phone().find("restaurix").size)
    }

    @Test fun anotherPersonNeverPublishesTheFirstOnesListings() = runBlocking {
        val a = Phone().login(); a.relay.net = Net.DOWN; val l = a.draft("Vélo Autruix"); a.listings.publish(l); a.engine.push(); ok(a.account.signOut(false)); a.relay.net = Net.UP
        a.login(); assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); assertEquals(ListingStatus.DRAFT, a.listings.get(l.id)!!.status); assertTrue(Phone().find("autruix").isEmpty())
    }

    @Test fun nothingIsMissedAroundTheFirstReadingOrACut() = runBlocking {
        val a = Phone().login(); val b = Phone().login(); val l = a.publish(a.draft("Banc Curseurix")); b.find("curseurix"); val c = ok(b.chat.open(l.id)); b.chat.send(c, "avant"); b.engine.push()
        a.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(a.engine.events())); a.relay.net = Net.UP
        ok(a.engine.events()); assertEquals(listOf("avant"), a.chat.messages(c).first().map { it.body })
        b.chat.send(c, "pendant"); b.engine.push(); a.relay.net = Net.LOSE_ANSWERS; assertEquals(Outcome.OFFLINE, failed(a.engine.events())); a.relay.net = Net.UP
        assertEquals(listOf(EventType.MESSAGE), ok(a.engine.events()).map { it.type }); assertEquals(listOf("avant", "pendant"), a.chat.messages(c).first().map { it.body })
    }

    @Test fun suspiciousListingTellsItsAuthorWhy() = runBlocking { val a = Phone().login(); val l = a.publish(a.draft("Téléphone neuf scellé").copy(description = "Paiement à l'avance par Western Union")); assertEquals(ListingStatus.REVIEW, l.status); assertEquals("ADVANCE_PAYMENT", l.statusNote); assertTrue(Phone().find("scellé").isEmpty()) }

    @Test fun exportAndErasureWork() = runBlocking { val a = Phone().login(name = "Nom à effacer"); val l = a.publish(a.draft("Chaise Effacix")); val f = ok(a.account.export()).readText(); assertTrue("Nom à effacer" in f && "Chaise Effacix" in f)
        ok(a.account.deleteAccount()); assertNull(a.session.current); assertNull(a.listings.get(l.id)); assertEquals("", a.settings.current().profile.name); assertTrue(Phone().find("effacix").isEmpty()) }
}
