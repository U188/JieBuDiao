package com.iduanju.jiebudiao.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPlaylistAccountScopeTest {
    @Test fun snapshotsFollowVerifiedPluginOwnersAndDropUnknownOwners() {
        val snapshots = listOf(
            MusicPlaylist("cloud:a:1", "A", "", pluginId = "com.example.a", remoteId = "1"),
            MusicPlaylist("cloud:b:1", "B", "", pluginId = "com.example.b", remoteId = "1"),
            MusicPlaylist("cloud:legacy:1", "Legacy", "", remoteId = "1"),
        )

        assertEquals(listOf("cloud:b:1"), retainCloudPlaylistsForAccounts(snapshots, setOf("com.example.b")).map { it.id })
        assertTrue(retainCloudPlaylistsForAccounts(snapshots, emptySet()).isEmpty())
    }
}
