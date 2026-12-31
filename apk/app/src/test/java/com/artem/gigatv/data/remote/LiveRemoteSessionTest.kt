package com.artem.gigatv.data.remote

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class LiveRemoteSessionTest {
    @Test fun onlyLiveCommandsReachTheActiveChannel() = runBlocking {
        val server = RemoteControlServer(RemoteAccess(), port = 0)
        try {
            val commands = mutableListOf<String>()
            val session = LiveRemoteSession(server, "Канал", this) { commands.add(it) }
            server.playerSession = session
            val accepted = listOf("play", "pause", "toggle", "previous", "next")
            for (cmd in accepted + listOf("seek", "seekBy", "speed", "audio")) {
                session.handle("""{"cmd":"$cmd","extra":true}""")
            }
            session.handle("{")
            yield()
            assertEquals(accepted, commands)

            session.handle("""{"cmd":"pause"}""")
            val newSession = RemoteCommandTarget { }
            server.playerSession = newSession
            session.close()
            yield()
            assertSame(newSession, server.playerSession)
            assertEquals(accepted, commands)
        } finally {
            server.stop()
        }
    }

    @Test fun newlyConnectedPhonesSeeCurrentStateAndExit() = runBlocking {
        val token = "a".repeat(64)
        val access = RemoteAccess()
        access.request(token, "127.0.0.1")
        access.resolve(access.pending.value!!, true)
        val server = RemoteControlServer(access, port = 0)
        val client = OkHttpClient()
        server.start()
        try {
            val request = Request.Builder().url("http://127.0.0.1:${server.listeningPort}/")
                .header("X-GigaTV-Token", token).build()
            fun state() = client.newCall(request).execute().use {
                Json.decodeFromString(RemoteState.serializer(), it.body!!.string())
            }
            val session = LiveRemoteSession(server, "Канал", this) { }
            server.playerSession = session
            session.publish(true)
            val playing = RemoteState(active = true, title = "Канал", playing = true, live = true)
            assertEquals(playing, state())
            session.publish(false)
            assertEquals(playing.copy(playing = false), state())
            session.close()
            session.publish(true)
            assertNull(server.playerSession)
            assertEquals(RemoteState(), state())
        } finally {
            server.stop()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
    }
}
