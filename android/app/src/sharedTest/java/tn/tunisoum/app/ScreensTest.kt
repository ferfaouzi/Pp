package tn.tunisoum.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import tn.tunisoum.app.ui.theme.ThemePreset

/** Parcours complets sur la vraie application (Hilt, Room, navigation), avec captures (voir Screenshot). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule val c = createAndroidComposeRule<MainActivity>()
    private fun s(id: Int, vararg a: Any) = c.activity.getString(id, *a)
    private fun wait(m: SemanticsMatcher) { c.waitUntilAtLeastOneExists(m, 20_000) }
    private fun tap(text: String, sub: Boolean = false) { wait(hasText(text, sub)); c.onAllNodesWithText(text, sub).filter(hasClickAction()).let { n -> if (n.fetchSemanticsNodes().isNotEmpty()) n.onFirst() else c.onAllNodesWithText(text, sub, useUnmergedTree = true).onFirst() }.run { runCatching { performScrollTo() }; performClick() }; c.waitForIdle() }
    private fun shot(name: String) { repeat(6) { Thread.sleep(120); c.waitForIdle() }; Screenshot.take(name) }
    /** Choisit la langue comme le ferait l'utilisateur, au premier écran. */
    private fun enter(lang: String = "Français", name: String? = null) { wait(hasText("Français")); tap(lang); c.waitUntil(20_000) { s(R.string.choose_language) == mapOf("Français" to "Choisissez votre langue", "العربية" to "اختر لغتك", "English" to "Choose your language")[lang] }; wait(hasText(s(R.string.start))); name?.let(::shot); tap(s(R.string.start)); wait(hasText(s(R.string.radar))); wait(hasText(s(R.string.promos))) }
    /** Tape la recherche, la valide au clavier et attend que la liste soit filtrée. */
    private fun open(title: String) {
        fun count() = c.onAllNodesWithText(c.activity.resources.getQuantityString(R.plurals.results, 28, 28)).fetchSemanticsNodes().size
        tap(s(R.string.tab_explore)); c.waitUntil(20_000) { count() == 1 }
        c.onNode(hasSetTextAction()).performTextInput(title); c.onNode(hasSetTextAction()).performImeAction(); c.waitUntil(20_000) { count() == 0 }; c.waitForIdle()
    }

    @Test fun browseCompareAndNegotiateInFrench() {
        enter(name = "01_bienvenue_fr"); shot("02_accueil_fr")
        c.onNode(hasScrollToIndexAction() and hasAnyChild(hasText(s(R.string.app_name)))).performScrollToIndex(5); shot("03_accueil_suite_fr")
        open("disjoncteur"); shot("04_recherche_fr"); tap("Novelec", true); wait(hasText(s(R.string.characteristics))); shot("05_fiche_fr")
        c.onNodeWithText(s(R.string.price_by_quantity)).performScrollTo(); shot("06_gros_fr")
        tap(s(R.string.contact)); shot("07_contact_demo_fr"); assertTrue(c.onAllNodesWithText("WhatsApp").fetchSemanticsNodes().isEmpty());
    }

    @Test fun negotiationFlow() {
        enter(); open("Moteur 2,2"); tap("triphasé", true); tap(s(R.string.negotiate)); wait(hasText(s(R.string.offer_unit)))
        c.onNode(hasText(s(R.string.offer_unit)) and hasSetTextAction()).performTextInput("420"); shot("08_offre_fr"); tap(s(R.string.save_offer)); wait(hasText(s(R.string.history))); shot("09_negociation_fr")
        c.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(s(R.string.counter_offer))); tap(s(R.string.they_accepted)); wait(hasText(s(R.string.confirm_deal))); shot("10_confirmation_fr"); tap(s(R.string.confirm))
        c.onNode(hasScrollToIndexAction()).performScrollToIndex(0); wait(hasText(s(R.string.neg_accepted)))
    }

    @Test fun radarFlow() {
        enter(); tap(s(R.string.radar)); wait(hasText(s(R.string.search_product))); c.onNode(hasSetTextAction()).performTextInput("ssd nova"); Thread.sleep(500); tap("1 To", true); wait(hasText(s(R.string.lowest))); shot("11_radar_fr")
        c.onNode(hasScrollToIndexAction()).performScrollToIndex(4); shot("12_radar_offres_fr")
    }

    @Test fun filtersAndSuggestions() {
        enter(); tap(s(R.string.tab_explore)); c.onNode(hasSetTextAction()).performTextInput("moteur"); wait(hasText("Moteurs électriques")); shot("26_suggestions_fr"); c.onNode(hasSetTextAction()).performImeAction()
        c.onNodeWithContentDescription(s(R.string.filters)).performClick(); tap(s(R.string.governorate)); tap("Tunis"); wait(hasText(s(R.string.delegation))); c.onNodeWithText(s(R.string.near_me)).performScrollTo(); shot("27_filtres_fr")
    }

    @Test fun toolsFlow() {
        enter(); tap(s(R.string.converter)); shot("13_convertisseur_fr"); wait(hasText(s(R.string.no_rates)))
        c.onNodeWithContentDescription(s(R.string.back)).performClick(); tap(s(R.string.tab_space)); shot("14_espace_fr"); tap(s(R.string.calculators))
        c.onAllNodes(hasSetTextAction()).onFirst().performTextInput("25"); shot("15_calculs_fr"); assertTrue(c.onAllNodesWithText("25,000", true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun publishFlowKeepsDraftAndQueuesListing() {
        enter(); tap(s(R.string.tab_publish)); wait(hasText(s(R.string.i_sell))); shot("16_publier_type_fr"); tap(s(R.string.i_sell)); tap("Électricité"); shot("17_publier_categorie_fr"); tap("Moteurs électriques"); tap(s(R.string.next)); wait(hasText(s(R.string.photo_pro))); shot("18_photo_pro_fr"); tap(s(R.string.next))
        fun type(id: Int, v: String) { c.onAllNodes(hasText(s(id)) and hasSetTextAction()).onFirst().performScrollTo().performTextInput(v); c.waitForIdle() }
        type(R.string.brand, "Leroy"); c.onAllNodes(hasText("Puissance") and hasSetTextAction()).onFirst().performScrollTo().performTextInput("2,2 kW"); c.onNodeWithText(s(R.string.use_title)).performScrollTo(); shot("19_annonce_pro_fr"); tap(s(R.string.use_title))
        tap(s(R.string.next)); wait(hasText(s(R.string.sale_mode))); tap(s(R.string.sale_both)); type(R.string.unit_price, "500"); tap(s(R.string.add_tier)); shot("20_prix_gros_fr"); c.onNodeWithContentDescription(s(R.string.remove)).performScrollTo().performClick()
        tap(s(R.string.next)); tap(s(R.string.next)); tap(s(R.string.governorate)); tap("Tunis"); tap(s(R.string.delegation)); shot("24_delegations_fr"); tap("Carthage", true); tap(s(R.string.next)); type(R.string.name_or_shop, "Atelier test"); type(R.string.phone_optional, "20123456"); shot("25_contact_prive_fr"); tap(s(R.string.next)); wait(hasText(s(R.string.publish_explain))); shot("21_apercu_fr")
        tap(s(R.string.publish)); wait(hasText(s(R.string.queued_explain))); shot("22_publiee_fr")
        assertTrue(c.onAllNodesWithText(s(R.string.status_queued)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun publishingWithoutDataListsWhatIsMissing() {
        enter(); tap(s(R.string.tab_publish)); tap(s(R.string.i_sell)); tap("Divers"); repeat(7) { tap(s(R.string.next)) }; tap(s(R.string.publish)); wait(hasText(s(R.string.missing_title))); shot("23_champs_manquants_fr")
        tap(s(R.string.issue_price), true); wait(hasText(s(R.string.step_price)))
    }

    @Test fun arabicRightToLeft() {
        enter("العربية", "30_bienvenue_ar"); shot("31_accueil_ar"); open("جرار"); shot("32_recherche_ar"); tap("Agrinova", true); wait(hasText(s(R.string.characteristics))); shot("33_fiche_ar")
        c.onNodeWithText(s(R.string.characteristics)).performScrollTo(); shot("34_fiche_suite_ar"); c.onNodeWithContentDescription(s(R.string.back)).performClick(); tap(s(R.string.tab_publish)); wait(hasText("الخطوة 1 من 9")); shot("35_publier_ar")
    }
    @Test fun arabicServices() {
        enter("العربية"); tap(s(R.string.consultation)); wait(hasText(s(R.string.filter_free))); shot("36_consultation_ar"); c.onNodeWithContentDescription(s(R.string.back)).performClick(); tap(s(R.string.transport)); shot("37_transport_ar"); c.onNodeWithContentDescription(s(R.string.back)).performClick()
        tap(s(R.string.radar)); Thread.sleep(400); tap("SSD Nova", true); wait(hasText(s(R.string.lowest))); shot("38_radar_ar")
    }
    @Test fun english() { enter("English"); shot("40_home_en"); open("tractor"); shot("41_search_en"); tap("Agrinova", true); wait(hasText(s(R.string.characteristics))); shot("42_product_en") }

    @Test fun themesAndZoom() {
        enter(); open("tracteur"); tap("Agrinova", true); wait(hasText(s(R.string.characteristics))); c.onNodeWithContentDescription("Tracteur Agrinova T75 — 75 ch — 2014 — 4 200 heures 1").performClick(); c.waitForIdle(); shot("50_zoom")
        c.onNodeWithContentDescription(s(R.string.close)).performClick(); c.onNodeWithContentDescription(s(R.string.back)).performClick(); tap(s(R.string.tab_space)); tap(s(R.string.settings)); wait(hasText(s(R.string.theme))); shot("51_parametres")
        fun theme(t: ThemePreset) { c.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText(s(t.label))); c.onAllNodesWithText(s(t.label)).onFirst().performClick(); c.waitForIdle() }
        theme(ThemePreset.GOLD_BLACK); shot("52_parametres_or"); c.onNodeWithContentDescription(s(R.string.back)).performClick(); tap(s(R.string.tab_home)); shot("53_accueil_or")
    }
}
