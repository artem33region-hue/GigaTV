package com.artem.gigatvremote

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class RemoteStateTest {
    @Test fun onlyExplicitLiveStateSelectsChannelControls() {
        val json = Json { ignoreUnknownKeys = true }
        fun state(text: String) = json.decodeFromString(RemoteState.serializer(), text)
        assertFalse(state("""{"active":true,"title":"Film","duration":0}""").live)
        assertFalse(state("""{"active":false}""").live)
        val channel = state("""{"active":true,"live":true,"title":"Канал","playing":false}""")
        assertTrue(channel.live)
        assertFalse(channel.playing)
        assertEquals("Канал", channel.title)
    }
}
