package com.iduanju.jiebudiao.core.util

class RecentMap<Key, Value>(private val capacity: Int) : LinkedHashMap<Key, Value>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Value>) = size > capacity
}
