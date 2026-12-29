package com.iduanju.jiebudiao.core.util

import java.io.File
import java.io.IOException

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
