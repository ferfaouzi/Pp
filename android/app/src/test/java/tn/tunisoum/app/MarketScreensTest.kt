package tn.tunisoum.app

import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import tn.tunisoum.app.data.*
import tn.tunisoum.app.data.TestServer.ok
import tn.tunisoum.domain.*
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.*
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey

/** La vraie application, écran par écran, contre le vrai serveur. L'autre personne est un second téléphone simulé. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MarketScreensTest {
    companion object { @BeforeClass @JvmStatic fun start() { FakeKeystore.install(); TestServer.start() }; @AfterClass @JvmStatic fun stop() = TestServer.stop() }
    private val c = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() { @OptIn(coil3.annotation.DelicateCoilApi::class) override fun before() = coil3.SingletonImageLoader.reset(); override fun after() = TestServer.reset() }).around(c)
    private var lang = "fr"
    private fun s(id: Int, vararg a: Any) = c.activity.getString(id, *a)
    private fun wait(m: SemanticsMatcher) = c.waitUntilAtLeastOneExists(m, 20_000)
    private fun tap(text: String, sub: Boolean = false) { wait(hasText(text, sub) and hasClickAction()); c.onAllNodes(hasText(text, sub) and hasClickAction()).onLast().run { runCatching { performScrollTo() }; performClick() }; c.waitForIdle() }
    private fun icon(id: Int) { wait(hasContentDescription(s(id)) and hasClickAction()); c.onAllNodes(hasContentDescription(s(id)) and hasClickAction()).onFirst().performClick(); c.waitForIdle() }
    private fun type(id: Int, v: String) { wait(hasText(s(id)) and hasSetTextAction()); c.onAllNodes(hasText(s(id)) and hasSetTextAction()).onFirst().run { runCatching { performScrollTo() }; performTextReplacement(v) }; c.waitForIdle() }
    private fun shot(name: String) { repeat(6) { Thread.sleep(120); c.waitForIdle() }; Screenshot.take("market_${lang}_$name") }
    private fun toEnd(m: SemanticsMatcher) { c.waitUntil(20_000) { runCatching { c.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(m) }.isSuccess } }

    @Test fun french() = journey("fr", "Français")
    @Test fun arabic() = journey("ar", "العربية")
    @Test fun english() = journey("en", "English")

    /**
     * Robolectric boucle sans fin dès qu'une boîte de dialogue contient un champ de texte, même un champ nu (robolectric/robolectric#9043).
     * La réception et l'avis passent donc par un second appareil du même compte ; les boîtes de dialogue se vérifient sur l'émulateur.
     */
    private suspend fun reviewed(number: String, order: String) { val twin = Phone().login(number); ok(twin.trade.pullOrders()); ok(twin.trade.act(order, OrderAction.RECEIVE, "")); ok(twin.trade.review(twin.trade.orders.first().single(), 5, "👍")) }

    private fun journey(code: String, language: String) = runBlocking {
        // Robolectric annonce un réseau sans accès à Internet ; un vrai téléphone connecté le déclare validé.
        val cm = c.activity.getSystemService(android.net.ConnectivityManager::class.java); org.robolectric.Shadows.shadowOf(cm.getNetworkCapabilities(cm.activeNetwork)).apply { addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET); addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        lang = code; val number = "ecran-$code-${java.util.UUID.randomUUID()}@example.test"
        val seller = Phone().login(name = "Maison Nour"); val photo = File(seller.ctx.cacheDir, "moteur.webp").apply { writeBytes(ApplicationProvider.getApplicationContext<android.content.Context>().assets.run { open("demo/" + list("demo")!!.first { it.startsWith("motor") && it.endsWith(".webp") }) }.use { it.readBytes() }) }
        val l = seller.publish(seller.draft("Moteur Marketix$code 2,2 kW", 520_000).copy(description = "Moteur triphasé révisé, prêt à monter.", media = listOf((seller.media.importPhoto(Uri.fromFile(photo), emptyList()) as ImportResult.Added).item)))

        wait(hasText("Français")); tap(language); c.waitUntil(20_000) { c.activity.resources.configuration.locales[0].language == code }; tap(s(R.string.start)); wait(hasText(s(R.string.radar)))
        tap(s(R.string.tab_space)); tap(s(R.string.settings)); type(R.string.server, seller.relay.url); type(R.string.test_key, TestServer.key!!); shot("01_serveur_de_test"); tap(s(R.string.save)); icon(R.string.back)

        shot("02_espace_sans_compte"); tap(s(R.string.sign_in)); type(R.string.email, number); type(R.string.password, "Faux12345"); shot("03_connexion"); c.onAllNodes(hasText(s(R.string.sign_in)) and hasClickAction()).onLast().performScrollTo().performClick(); wait(hasText(s(R.string.err_credentials))); shot("04_mot_de_passe_faux")
        tap(s(R.string.create_account)); type(R.string.name_or_shop, "Sami B."); type(R.string.password, PASSWORD); shot("05_compte"); c.onAllNodes(hasText(s(R.string.create_account)) and hasClickAction()).onLast().performScrollTo().performClick(); wait(hasText("Sami B.", true))

        tap(s(R.string.tab_explore)); c.onNode(hasSetTextAction()).performTextInput("marketix$code"); c.onNode(hasSetTextAction()).performImeAction(); tap("Marketix$code 2,2", true); wait(hasText(s(R.string.negotiate))); shot("06_annonce")
        tap(s(R.string.contact)); shot("07_contact"); tap(s(R.string.show_number)); wait(hasText("20 123 456", true) or hasText("20123456", true) or hasText("WhatsApp")); shot("08_numero"); tap(s(R.string.send_in_app))

        wait(hasContentDescription(s(R.string.add_photo))); val chat = seller.chat; c.waitUntil(20_000) { runBlocking { ok(chat.pull()); chat.conversations.first().any { it.lastMessage.isNotEmpty() } } }; val conv = chat.conversations.first().single().id; chat.send(conv, mapOf("ar" to "أهلا، المحرّك مازال موجود.", "en" to "Hello, the motor is still available.")[code] ?: "Bonjour, le moteur est toujours disponible."); chat.send(conv, "", (seller.media.importPhoto(Uri.fromFile(photo), emptyList()) as ImportResult.Added).item); seller.engine.push()
        wait(hasContentDescription(s(R.string.photo_message))); shot("09_conversation"); seller.relay.net = Net.DOWN; c.onNode(hasSetTextAction()).performTextInput("OK 👍"); icon(R.string.send); wait(hasText(s(R.string.msg_pending))); shot("10_message_en_attente"); seller.relay.net = Net.UP; c.waitUntilDoesNotExist(hasText(s(R.string.msg_pending)), 70_000)
        icon(R.string.more); wait(hasText(s(R.string.report_user))); shot("11_menu"); c.onNodeWithText(s(R.string.see_seller)).performClick(); wait(hasText(s(R.string.seller_listings))); icon(R.string.back); icon(R.string.back)

        if (c.onAllNodesWithText(s(R.string.negotiate)).fetchSemanticsNodes().isEmpty()) tap(s(R.string.close)); tap(s(R.string.negotiate)); type(R.string.offer_unit, "450"); shot("12_offre"); tap(s(R.string.send_offer_online)); wait(hasText(s(R.string.waiting_answer, if (code == "ar") "\u2068Maison Nour\u2069" else "Maison Nour"))); shot("13_offre_envoyee")
        ok(seller.engine.events()); val n = seller.trade.negotiations.first().single(); ok(seller.trade.counter(n, Party.SELLER, 1, 480_000, "")); toEnd(hasText(s(R.string.accept))); shot("14_contre_offre"); tap(s(R.string.accept)); tap(s(R.string.confirm)); toEnd(hasText(s(R.string.place_order))); tap(s(R.string.place_order))
        wait(hasText(s(R.string.order_delivery))); c.onNodeWithText(s(R.string.order_delivery)).performClick(); type(R.string.order_address, "12, rue de Carthage, Tunis"); shot("15_commander"); tap(s(R.string.place_order)); wait(hasText(s(R.string.act_cancel))); shot("16_commande")
        ok(seller.engine.events()); val o = seller.trade.orders.first().single().id; ok(seller.trade.act(o, OrderAction.CONFIRM, "")); ok(seller.trade.act(o, OrderAction.SHIP, "")); wait(hasText(s(R.string.act_receive))); shot("17_expediee"); reviewed(number, o)
        icon(R.string.back); toEnd(hasText(s(R.string.view_order))); tap(s(R.string.view_order)); c.waitUntilDoesNotExist(hasText(s(R.string.act_receive)), 20_000); shot("18_commande_recue"); icon(R.string.back); icon(R.string.back); wait(hasText(s(R.string.negotiate)))
        tap(s(R.string.see_seller)); wait(hasText(s(R.string.reviews))); shot("19_vendeur"); icon(R.string.back); icon(R.string.back)
        tap(s(R.string.tab_messages)); wait(hasText(s(R.string.conversations))); c.waitUntilDoesNotExist(hasText("1"), 5_000); shot("20_messages"); tap(s(R.string.tab_space)); tap(s(R.string.notifications)); wait(hasText(s(R.string.notif_order))); shot("23_notifications"); icon(R.string.back); wait(hasText(s(R.string.my_orders))); shot("21_espace"); tap(s(R.string.settings)); c.onNodeWithText(s(R.string.delete_account)).performScrollTo(); shot("22_compte")
        tap(s(R.string.sign_out)); wait(hasText(s(R.string.sign_out_body), true)); tap(s(R.string.sign_out)); c.waitUntilDoesNotExist(hasText(s(R.string.delete_account)), 20_000); icon(R.string.back); wait(hasText(s(R.string.sign_in)))
        Unit
    }
}

/** Robolectric n'a pas de coffre Android : celui-ci garde la clé en mémoire. Le vrai coffre se vérifie sur un appareil. */
object FakeKeystore {
    private val keys = Collections.synchronizedMap(HashMap<String, Key>())
    fun install() { if (Security.getProvider("AndroidKeyStore") == null) Security.addProvider(object : Provider("AndroidKeyStore", 1.0, "test") {}.apply { put("KeyStore.AndroidKeyStore", Store::class.java.name); put("KeyGenerator.AES", Generator::class.java.name) }) }
    class Generator : KeyGeneratorSpi() {
        private lateinit var alias: String
        override fun engineInit(r: SecureRandom?) = Unit; override fun engineInit(size: Int, r: SecureRandom?) = Unit
        override fun engineInit(p: AlgorithmParameterSpec, r: SecureRandom?) { alias = (p as android.security.keystore.KeyGenParameterSpec).keystoreAlias }
        override fun engineGenerateKey(): SecretKey = KeyGenerator.getInstance("AES", "SunJCE").apply { init(256) }.generateKey().also { keys[alias] = it }
    }
    class Store : KeyStoreSpi() {
        override fun engineGetKey(a: String, p: CharArray?) = keys[a]; override fun engineContainsAlias(a: String) = a in keys; override fun engineSize() = keys.size; override fun engineIsKeyEntry(a: String) = a in keys
        override fun engineLoad(i: InputStream?, p: CharArray?) = Unit; override fun engineStore(o: OutputStream?, p: CharArray?) = Unit; override fun engineAliases() = Collections.enumeration(keys.keys); override fun engineDeleteEntry(a: String) { keys.remove(a) }
        override fun engineGetCertificate(a: String) = null; override fun engineGetCertificateChain(a: String) = null; override fun engineGetCertificateAlias(c: java.security.cert.Certificate?) = null; override fun engineIsCertificateEntry(a: String) = false; override fun engineGetCreationDate(a: String) = java.util.Date()
        override fun engineSetKeyEntry(a: String, k: Key, p: CharArray?, c: Array<out java.security.cert.Certificate>?) = Unit; override fun engineSetKeyEntry(a: String, k: ByteArray, c: Array<out java.security.cert.Certificate>?) = Unit; override fun engineSetCertificateEntry(a: String, c: java.security.cert.Certificate?) = Unit
    }
}
