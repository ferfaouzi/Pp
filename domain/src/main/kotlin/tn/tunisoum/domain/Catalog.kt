package tn.tunisoum.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class LocalizedText(val fr: String, val ar: String, val en: String) {
    operator fun get(lang: String) = when (lang) { "ar" -> ar; "en" -> en; else -> fr }
    val all get() = "$fr $ar $en"
}

/** [inTitle] : l'attribut compte dans le titre proposé par ANNONCE PRO. */
@Serializable
data class AttributeDef(val id: String, val name: LocalizedText, val hint: String = "", val numeric: Boolean = false, val inTitle: Boolean = false)

@Serializable
data class Subcategory(val id: String, val name: LocalizedText, val attributes: List<String> = emptyList(), val photoGuide: String? = null, val hidden: Boolean = false)

@Serializable
data class Category(val id: String, val icon: String, val name: LocalizedText, val subcategories: List<Subcategory>,
    val attributes: List<String> = emptyList(), val photoGuide: String = "default",
    /** Masquée par l'administration : elle ne se choisit plus, mais les annonces qui l'utilisent gardent leur nom de rubrique. */
    val hidden: Boolean = false)

/** Catalogue piloté par les données : ajouter un domaine ne demande aucune modification du code. */
@Serializable
data class Catalog(val version: Int, val attributes: List<AttributeDef>, val photoGuides: Map<String, List<LocalizedText>>, val categories: List<Category>) {
    /** Ce que la personne peut choisir. */
    val shown: List<Category> get() = categories.filterNot { it.hidden }.map { c -> if (c.subcategories.any { it.hidden }) c.copy(subcategories = c.subcategories.filterNot { it.hidden }) else c }
    fun category(id: String?) = categories.find { it.id == id }
    fun subcategory(categoryId: String?, id: String?) = category(categoryId)?.subcategories?.find { it.id == id }
    fun attribute(id: String) = attributes.find { it.id == id }
    fun attributesFor(categoryId: String?, subId: String?): List<AttributeDef> {
        val ids = subcategory(categoryId, subId)?.attributes?.takeIf { it.isNotEmpty() } ?: category(categoryId)?.attributes.orEmpty()
        return ids.mapNotNull(::attribute)
    }
    fun photoGuide(categoryId: String?, subId: String?): List<LocalizedText> =
        photoGuides[subcategory(categoryId, subId)?.photoGuide ?: category(categoryId)?.photoGuide ?: "default"] ?: photoGuides["default"].orEmpty()

    /** Références internes cohérentes : utilisé par les tests et au chargement d'un catalogue distant. */
    fun problems(): List<String> = buildList {
        val attr = attributes.map { it.id }.toSet()
        if (categories.map { it.id }.toSet().size != categories.size) add("duplicate category")
        for (c in categories) {
            if (c.subcategories.map { it.id }.toSet().size != c.subcategories.size) add("duplicate subcategory in ${c.id}")
            (c.attributes + c.subcategories.flatMap { it.attributes }).filterNot { it in attr }.forEach { add("${c.id}: unknown attribute $it") }
            (listOf(c.photoGuide) + c.subcategories.mapNotNull { it.photoGuide }).filterNot { it in photoGuides }.forEach { add("${c.id}: unknown guide $it") }
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): Catalog = json.decodeFromString(serializer(), text)
    }
}

object Governorates {
    val all = listOf(
        "tunis" to LocalizedText("Tunis", "تونس", "Tunis"), "ariana" to LocalizedText("Ariana", "أريانة", "Ariana"),
        "ben_arous" to LocalizedText("Ben Arous", "بن عروس", "Ben Arous"), "manouba" to LocalizedText("La Manouba", "منوبة", "Manouba"),
        "nabeul" to LocalizedText("Nabeul", "نابل", "Nabeul"), "zaghouan" to LocalizedText("Zaghouan", "زغوان", "Zaghouan"),
        "bizerte" to LocalizedText("Bizerte", "بنزرت", "Bizerte"), "beja" to LocalizedText("Béja", "باجة", "Beja"),
        "jendouba" to LocalizedText("Jendouba", "جندوبة", "Jendouba"), "kef" to LocalizedText("Le Kef", "الكاف", "Kef"),
        "siliana" to LocalizedText("Siliana", "سليانة", "Siliana"), "sousse" to LocalizedText("Sousse", "سوسة", "Sousse"),
        "monastir" to LocalizedText("Monastir", "المنستير", "Monastir"), "mahdia" to LocalizedText("Mahdia", "المهدية", "Mahdia"),
        "sfax" to LocalizedText("Sfax", "صفاقس", "Sfax"), "kairouan" to LocalizedText("Kairouan", "القيروان", "Kairouan"),
        "kasserine" to LocalizedText("Kasserine", "القصرين", "Kasserine"), "sidi_bouzid" to LocalizedText("Sidi Bouzid", "سيدي بوزيد", "Sidi Bouzid"),
        "gabes" to LocalizedText("Gabès", "قابس", "Gabes"), "medenine" to LocalizedText("Médenine", "مدنين", "Medenine"),
        "tataouine" to LocalizedText("Tataouine", "تطاوين", "Tataouine"), "gafsa" to LocalizedText("Gafsa", "قفصة", "Gafsa"),
        "tozeur" to LocalizedText("Tozeur", "توزر", "Tozeur"), "kebili" to LocalizedText("Kébili", "قبلي", "Kebili"),
    )
    fun name(id: String, lang: String) = all.find { it.first == id }?.second?.get(lang) ?: id
}
