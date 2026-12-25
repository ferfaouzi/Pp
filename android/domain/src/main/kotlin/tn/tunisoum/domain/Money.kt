package tn.tunisoum.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** Montants stockés en millimes entiers (1 DT = 1000 millimes). Jamais de Float ni de Double. */
object Money {
    const val MILLIMES_PER_DT = 1000L

    /** Limite de saisie : un milliard de dinars. */
    const val MAX_MILLIMES = 1_000_000_000L * MILLIMES_PER_DT

    /**
     * Lit une saisie utilisateur : « 1250 », « 1 250,500 », « 1250.5 », chiffres arabes acceptés.
     * Renvoie null si la saisie est vide, négative, ambiguë ou a plus de 3 décimales.
     */
    fun parse(input: String): Long? {
        val value = parseDecimal(input) ?: return null
        if (value.stripTrailingZeros().scale() > 3) return null
        val millimes = value.movePointRight(3)
        return if (millimes > BigDecimal(MAX_MILLIMES)) null else millimes.longValueExact()
    }

    fun parseDecimal(input: String): BigDecimal? {
        val cleaned = buildString {
            for (c in input) when {
                c in '0'..'9' -> append(c)
                c.isDigit() -> append(Character.digit(c, 10))
                c == ',' || c == '.' || c == '٫' -> append('.')
                c.isWhitespace() || c == '\u00A0' || c == '\u202F' -> Unit
                else -> return null
            }
        }
        if (cleaned.length > 24 || !Regex("""\d+(\.\d*)?|\.\d+""").matches(cleaned)) return null
        return BigDecimal(cleaned)
    }

    /** « 1 250,000 DT ». Espaces insécables : le montant ne se coupe jamais en fin de ligne. */
    fun format(millimes: Long, suffix: String = "DT"): String {
        val number = formatDecimal(BigDecimal.valueOf(millimes, 3), 3)
        return if (suffix.isEmpty()) number else "$number\u00A0$suffix"
    }

    /** Texte éditable, sans zéros inutiles : 15000 → « 15 », 15500 → « 15,5 ». */
    fun toInput(millimes: Long): String =
        BigDecimal.valueOf(millimes, 3).stripTrailingZeros().toPlainString().replace('.', ',')

    fun formatDecimal(value: BigDecimal, decimals: Int): String {
        val plain = value.setScale(decimals, RoundingMode.HALF_UP).toPlainString()
        val negative = plain.startsWith("-")
        val parts = plain.removePrefix("-").split('.')
        val grouped = parts[0].reversed().chunked(3).joinToString("\u00A0").reversed()
        return (if (negative) "-" else "") + grouped + if (parts.size > 1) ",${parts[1]}" else ""
    }

    fun ofDecimal(value: BigDecimal): Long =
        value.movePointRight(3).setScale(0, RoundingMode.HALF_UP).longValueExact()

    fun toDecimal(millimes: Long): BigDecimal = BigDecimal.valueOf(millimes, 3)
}
