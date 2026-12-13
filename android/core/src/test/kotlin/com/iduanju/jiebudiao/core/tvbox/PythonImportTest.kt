package com.iduanju.jiebudiao.core.tvbox

import com.iduanju.jiebudiao.core.util.Bytes
import com.iduanju.jiebudiao.core.util.ProviderException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class PythonImportTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun config(snapshot: PythonImport) =
        (TVBoxConfig.parse(snapshot.json, "clan://localhost/${snapshot.fileName}") as ParsedConfig.Config).config

    private fun entry(name: String, value: String = "abc") = PythonImport.Entry(name) { value.byteInputStream() }

    @Test fun scanFiltersAndBuildsLocalPythonSites() {
        val dir = tmp.newFolder("scripts")
        File(dir, "Z.PY").writeText("abc")
        File(dir, "a.b.py").writeText("abc")
        File(dir, "__INIT__.Py").createNewFile()
        File(dir, ".hidden.py").createNewFile()
        File(dir, "other.txt").createNewFile()
        File(tmp.newFolder("scripts", "sub.py"), "nested.py").createNewFile()
        Files.createSymbolicLink(File(dir, "link.py").toPath(), tmp.newFile("outside.py").toPath())

        val snapshot = PythonImport.scan("${dir.path}/./")
        val sourceId = RepoRecord.id("folder:${dir.canonicalPath}")
        assertEquals("python-$sourceId.json", snapshot.fileName)
        assertEquals("Python · scripts", snapshot.title)
        val parsed = config(snapshot)
        assertTrue(parsed.hasCode)
        assertEquals(listOf("a.b", "Z"), parsed.sites.map { it.name })
        assertEquals(listOf("a.b.py", "Z.PY").map { "$sourceId-${RepoRecord.id(it)}" }, parsed.sites.map { it.key })
        val hashName = "tvbpy-ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.py"
        val local = tmp.newFolder("local")
        val attachment = File(local, "a.b.py").apply { writeText("existing") }
        snapshot.saveScripts(local)
        val net = TVBoxNet(local)
        for (site in parsed.sites) {
            assertEquals(3, site.type)
            assertEquals(SiteKind.Py, site.kind)
            assertEquals("clan://localhost/$hashName", site.api)
            assertEquals(File(local, hashName).canonicalFile, net.localFile(site.api))
            assertEquals("abc", net.localFile(site.api)!!.readText())
        }
        assertEquals("existing", attachment.readText())
    }

    @Test fun reservesOnlyGeneratedAttachmentNames() {
        val digest = "0123456789abcdef".repeat(4)
        val name = "tvbpy-$digest.py"
        assertTrue(PythonImport.isReservedName(name))
        assertTrue(PythonImport.isReservedName(name.uppercase()))
        for (ordinary in listOf("$digest.py", "x$name", "$name.py", "tvbpy-$digest.js", "tvbpy-${digest.drop(1)}.py",
            "tvbpy-${digest}0.py", "tvbpy-g${digest.drop(1)}.py", "tvbpy-${digest}xpy", "tvbpy-example.py")) {
            assertFalse(ordinary, PythonImport.isReservedName(ordinary))
        }
    }

    @Test fun reimportPreservesIdentityAndOnlyChangedBytesChangeConfig() {
        val uri = "content://provider/tree/123"
        val entries = listOf(entry("x.py"), entry("y.py", "old"))
        fun folder(items: List<PythonImport.Entry>) = PythonImport.folder(uri, "目录", items.asSequence())
        val first = folder(entries)
        val same = folder(entries.reversed())
        val changed = folder(listOf(entries.first(), entry("y.py", "new")))
        assertEquals("python-${RepoRecord.id("folder:$uri")}.json", first.fileName)
        assertEquals(first.fileName, changed.fileName)
        assertEquals(first.json, same.json)
        assertNotEquals(first.json, changed.json)
        val oldSite = config(first).sites.last()
        val newSite = config(changed).sites.last()
        assertEquals(oldSite.key, newSite.key)
        assertNotEquals(oldSite.api, newSite.api)

        val local = tmp.newFolder("local")
        val net = TVBoxNet(local)
        first.saveScripts(local)
        same.saveScripts(local)
        changed.saveScripts(local)
        assertEquals("old", net.localFile(oldSite.api)!!.readText())
        assertEquals("new", net.localFile(newSite.api)!!.readText())
        val damaged = net.localFile(newSite.api)!!
        damaged.writeText("bad")
        assertThrows(IOException::class.java) { changed.saveScripts(local) }
        assertEquals("bad", damaged.readText())
    }

    @Test fun identicalScriptsHaveDistinctKeysAcrossFoldersAndSingleFile() {
        val uri = "content://provider/tree/123"
        val otherUri = "content://provider/tree/456"
        fun folder(source: String) = PythonImport.folder(source, "目录", sequenceOf(entry("x.py")))
        val single = PythonImport.single(uri, entry("x.py"))
        val fileId = RepoRecord.id("file:$uri")
        assertEquals("python-$fileId.json", single.fileName)
        assertEquals("Python · x.py", single.title)
        val sites = listOf(folder(uri), folder(otherUri), single).map { config(it).sites.single() }
        assertEquals(1, sites.map { it.api }.distinct().size)
        assertEquals(3, sites.map { it.key }.distinct().size)
        assertEquals("$fileId-${RepoRecord.id("x.py")}", sites.last().key)
    }

    @Test fun whitespaceNamesUseTheirExactBytesForKeys() {
        val sourceId = RepoRecord.id("folder:uri")
        val sites = config(PythonImport.folder("uri", "folder", sequenceOf(entry("x.py"), entry(" x.py")))).sites
        assertEquals(2, sites.map { it.key }.distinct().size)
        assertEquals(setOf(
            "$sourceId-${RepoRecord.id("x.py")}",
            "$sourceId-${Bytes.hex(Bytes.md5(" x.py")).take(12)}",
        ), sites.map { it.key }.toSet())
    }

    @Test fun invalidSourcesFailBeforePublishing() {
        val dir = tmp.newFolder("scripts")
        assertThrows(ProviderException::class.java) { PythonImport.scan("relative") }
        assertThrows(ProviderException::class.java) { PythonImport.scan(dir.path) }
        File(dir, "empty.py").createNewFile()
        assertThrows(ProviderException::class.java) { PythonImport.scan(dir.path) }
        for (name in listOf(".hidden.py", "__init__.py", "other.txt")) {
            assertThrows(ProviderException::class.java) { PythonImport.single("uri", entry(name)) }
        }
        assertThrows(ProviderException::class.java) {
            PythonImport.folder("uri", "folder", sequenceOf(entry("x.py"), entry("X.PY")))
        }
        val broken = PythonImport.Entry("broken.py") { throw IOException("unavailable") }
        val failure = assertThrows(IOException::class.java) { PythonImport.single("uri", broken) }
        assertTrue(failure.message!!.contains("broken.py"))
    }

    @Test fun limitsCountAndActualStreamBytes() {
        fun many(count: Int) = PythonImport.folder("uri", "folder", (1..count).asSequence().map { entry("$it.py") })
        assertEquals(100, config(many(100)).sites.size)
        assertThrows(ProviderException::class.java) { many(101) }

        val data = ByteArray((4 shl 20) + 10)
        val oversized = data.inputStream()
        val error = assertThrows(ProviderException::class.java) {
            PythonImport.single("uri", PythonImport.Entry("huge.py") { oversized })
        }
        assertTrue(error.message!!.contains("4 MiB"))
        assertEquals(9, oversized.available())

        val full = (1..3).map { PythonImport.Entry("$it.py") { data.inputStream(0, 4 shl 20) } }
        assertEquals(3, config(PythonImport.folder("uri", "folder", full.asSequence())).sites.size)
        val overflow = assertThrows(ProviderException::class.java) {
            PythonImport.folder("uri", "folder", (full + entry("4.py", "x")).asSequence())
        }
        assertTrue(overflow.message!!.contains("12 MiB"))
    }

    @Test fun enumerationOnlyIgnoresDocumentedUnknownCountSentinel() {
        PythonImport.validateEnumerationCounts(3, 1, -1)
        PythonImport.validateEnumerationCounts(3, 1, null)
        PythonImport.validateEnumerationCounts(3, 1, 3)
        for (invalid in listOf(-2, -10, 2, 4)) {
            assertThrows(IOException::class.java) {
                PythonImport.validateEnumerationCounts(3, 1, invalid)
            }
        }
    }
}
