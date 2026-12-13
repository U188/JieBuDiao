package com.iduanju.jiebudiao.tvbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PythonImportMimeTest {
    @Test fun acceptsCommonSafFileMimesAndNullProviderMime() {
        listOf("application/octet-stream", "text/plain", "text/x-python", "text/x-python; charset=utf-8", "application/json", null)
            .forEach { assertTrue("$it", isPythonImportFileMime(it)) }
    }

    @Test fun rejectsKnownNonFileMimeSentinels() {
        listOf("vnd.android.document/directory", "application/vnd.android.document/directory", "application/x-symlink",
            "application/x-fifo", "application/x-socket", "application/x-device", "inode/directory", "inode/socket", "inode/blockdevice", "")
            .forEach { assertFalse("$it", isPythonImportFileMime(it)) }
    }
}
