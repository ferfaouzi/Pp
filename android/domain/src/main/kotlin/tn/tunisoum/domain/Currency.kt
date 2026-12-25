package tn.tunisoum.domain

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

data class CurrencyInfo(val code: String, val decimals: Int, val symbol: String, val ar: String, val fr: String, val en: String) {
    fun name(lang: String) = when (lang) { "ar" -> ar; "en" -> en; else -> fr }
}

object Currencies {
    val all = listOf(
        CurrencyInfo("TND", 3, "DT", "دينار تونسي", "Dinar tunisien", "Tunisian dinar"),
        CurrencyInfo("EUR", 2, "€", "أورو", "Euro", "Euro"),
        CurrencyInfo("USD", 2, "$", "دولار أمريكي", "Dollar américain", "US dollar"),
        CurrencyInfo("GBP", 2, "£", "جنيه إسترليني", "Livre sterling", "Pound sterling"),
        CurrencyInfo("CAD", 2, "CA$", "دولار كندي", "Dollar canadien", "Canadian dollar"),
        CurrencyInfo("CHF", 2, "CHF", "فرنك سويسري", "Franc suisse", "Swiss franc"),
        CurrencyInfo("MAD", 2, "MAD", "درهم مغربي", "Dirham marocain", "Moroccan dirham"),
        CurrencyInfo("DZD", 2, "DZD", "دينار جزائري", "Dinar algérien", "Algerian dinar"),
        CurrencyInfo("LYD", 3, "LYD", "دينار ليبي", "Dinar libyen", "Libyan dinar"),
        CurrencyInfo("EGP", 2, "EGP", "جنيه مصري", "Livre égyptienne", "Egyptian pound"),
        CurrencyInfo("SAR", 2, "SAR", "ريال سعودي", "Riyal saoudien", "Saudi riyal"),
        CurrencyInfo("AED", 2, "AED", "درهم إماراتي", "Dirham des Émirats", "UAE dirham"),
        CurrencyInfo("QAR", 2, "QAR", "ريال قطري", "Riyal qatari", "Qatari riyal"),
        CurrencyInfo("KWD", 3, "KWD", "دينار كويتي", "Dinar koweïtien", "Kuwaiti dinar"),
        CurrencyInfo("TRY", 2, "₺", "ليرة تركية", "Livre turque", "Turkish lira"),
        CurrencyInfo("CNY", 2, "CN¥", "يوان صيني", "Yuan chinois", "Chinese yuan"),
        CurrencyInfo("JPY", 0, "¥", "ين ياباني", "Yen japonais", "Japanese yen"),
    )
    private val byCode = all.associateBy { it.code }
    operator fun get(code: String): CurrencyInfo? = byCode[code]
}

/** [rates] : unités de chaque devise pour 1 unité de [base], telles que publiées par [source]. */
data class RateTable(
    val base: String,
    val rates: Map<String, BigDecimal>,
    val publishedAtMillis: Long,
    val source: String,
)

object CurrencyConverter {
    /** Null si l'un des taux manque : on n'invente jamais un taux. */
    fun rate(table: RateTable, from: String, to: String): BigDecimal? {
        fun perBase(code: String) = if (code == table.base) BigDecimal.ONE else table.rates[code]
        val f = perBase(from)?.takeIf { it.signum() > 0 } ?: return null
        val t = perBase(to)?.takeIf { it.signum() > 0 } ?: return null
        return t.divide(f, MathContext.DECIMAL64)
    }

    fun convert(table: RateTable, amount: BigDecimal, from: String, to: String): BigDecimal? =
        rate(table, from, to)?.multiply(amount)?.setScale(Currencies[to]?.decimals ?: 2, RoundingMode.HALF_UP)

    fun format(amount: BigDecimal, code: String): String {
        val info = Currencies[code]
        return Money.formatDecimal(amount, info?.decimals ?: 2) + "\u00A0" + (info?.symbol ?: code)
    }
}
