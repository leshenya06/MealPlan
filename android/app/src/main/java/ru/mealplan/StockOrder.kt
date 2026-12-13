package ru.mealplan

import java.math.BigDecimal
import java.text.Collator
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")
private val maxStockAmount = BigDecimal("1000000000000000000")

internal fun visibleStockProducts(
    products: List<Product>,
    stock: Map<Int, String>,
    query: String
): List<Product> {
    val search = query.trim().searchText()
    val names = Collator.getInstance(russian)
    return products.asSequence()
        .filter { it.name.searchText().contains(search) }
        .map { it to stockOrderAmount(stock[it.id], it.unit) }
        .sortedWith(compareByDescending<Pair<Product, BigDecimal>> { it.second }
            .thenComparator { a, b -> names.compare(a.first.name, b.first.name) }
            .thenBy { it.first.id })
        .map { it.first }
        .toList()
}

private fun stockOrderAmount(value: String?, unit: String): BigDecimal {
    val amount = value?.trim()?.replace(',', '.')?.toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 && it <= maxStockAmount } ?: return BigDecimal.ZERO
    // Comparison only: one litre, one kilogram, and ten pieces have the same weight in this order.
    return when (unit.trim().lowercase(russian).trimEnd('.')) {
        "л", "кг" -> amount.movePointRight(3)
        "шт" -> amount.movePointRight(2)
        "г", "мл" -> amount
        else -> BigDecimal.ZERO
    }
}

private fun String.searchText() = lowercase(russian).replace('ё', 'е')
