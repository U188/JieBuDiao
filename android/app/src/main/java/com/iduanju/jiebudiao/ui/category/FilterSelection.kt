package com.iduanju.jiebudiao.ui.category

/** Pure filter state helpers shared by phone and TV discovery. */
object FilterSelection {
    const val SINGLE = 2
    const val MULTI = 1

    fun isMulti(selectType: Int, dimension: String): Boolean = dimension != "genre" && selectType == MULTI

    fun toggle(current: List<String>, value: String, multi: Boolean): List<String> {
        if (value.isEmpty()) return emptyList()
        if (!multi) return listOf(value)
        return if (value in current) current - value else current + value
    }

    fun flatten(filters: Map<String, List<String>>): List<String> =
        filters.values.flatten().filter(String::isNotBlank).distinct().sorted()
}
