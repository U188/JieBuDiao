package com.iduanju.jiebudiao.core.util

import java.io.File
import java.io.IOException

private val atomicPartName = Regex("idj-[0-9]+\\.part")

fun File.isAtomicWritePart(): Boolean = atomicPartName.matches(name)

fun File.replaceAtomically(write: (File) -> Unit) {
    val directory = absoluteFile.parentFile ?: throw IOException("没有可用的保存目录")
    directory.mkdirs()
    val temporary = File.createTempFile("idj-", ".part", directory)
    try {
        write(temporary)
        if (!temporary.renameTo(this)) throw IOException("无法替换文件：$name")
    } finally {
        temporary.delete()
    }
}
