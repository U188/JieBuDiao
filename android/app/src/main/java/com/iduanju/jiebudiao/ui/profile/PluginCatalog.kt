package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal const val PluginPageSize = 10
internal const val DirectPluginLimit = 8

internal enum class PluginTab(val title: String, val hint: String) {
    Installed("已安装", "搜索全部插件名称或类型"),
    Subscriptions("订阅", "搜索订阅名称或链接"),
    Sites("采集站", "搜索采集站名称或接口地址"),
}

internal class PluginPage(val category: String? = null, val filter: String = "all", val scroll: LazyListState = LazyListState()) {
    var number by mutableIntStateOf(1)
        private set

    fun goTo(page: Int) {
        number = page
        scroll.requestScrollToItem(0)
    }
}

internal class PluginCatalog {
    private var browse by mutableStateOf(PluginPage())
    private var results by mutableStateOf<PluginPage?>(null)
    var query by mutableStateOf("")
        private set
    val page get() = results ?: browse
    val category get() = browse.category
    val searching get() = results != null
    val directoryScroll = LazyListState()

    fun search(value: String) {
        query = value
        results = if (value.isBlank()) null else PluginPage(filter = results?.filter ?: "all")
    }

    fun open(category: String? = null, filter: String = "all") {
        search("")
        browse = PluginPage(category, filter)
    }

    fun filter(value: String) {
        if (page.filter == value) return
        if (searching) results = PluginPage(filter = value) else open(category, value)
    }
}

internal class PluginBrowser {
    private val catalogs = PluginTab.entries.associateWith { PluginCatalog() }
    var tab by mutableStateOf(PluginTab.Installed)
        private set
    val catalog get() = catalogs.getValue(tab)
    var managing by mutableStateOf(false)
        private set
    var selected by mutableStateOf(emptySet<String>())

    fun switchTo(target: PluginTab) {
        if (target == tab) return
        manage(false)
        tab = target
    }

    fun manage(enabled: Boolean) {
        managing = enabled
        selected = emptySet()
    }

    fun toggle(ids: Collection<String>) {
        selected = if (selected.containsAll(ids)) selected - ids.toSet() else selected + ids
    }

    fun back(onExit: () -> Unit) {
        when {
            managing -> manage(false)
            catalog.searching -> catalog.search("")
            catalog.category != null || catalog.page.filter != "all" -> catalog.open()
            else -> onExit()
        }
    }
}

internal fun pluginPageCount(size: Int) = ((size + PluginPageSize - 1) / PluginPageSize).coerceAtLeast(1)

internal fun <T> List<T>.pluginPage(number: Int): List<T> {
    val offset = (number.coerceIn(1, pluginPageCount(size)) - 1) * PluginPageSize
    return subList(offset, minOf(size, offset + PluginPageSize))
}
