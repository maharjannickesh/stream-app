package com.nickesh.streamapp.live

import com.nickesh.streamapp.data.Channel
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveHeroTest {
    private val channel = Channel(1, "Sky Sports", null, null, "7", "UK", false)

    @Test
    fun `a programme with artwork is shown over it`() =
        assertEquals(HeroFloor.Image("http://img/a.jpg"), heroFloor(channel, "http://img/a.jpg"))

    @Test
    fun `without artwork the floor is the gradient`() {
        assertEquals(HeroFloor.Gradient, heroFloor(channel, null))
        assertEquals(HeroFloor.Gradient, heroFloor(channel, " "))
    }

    @Test
    fun `with no channel the floor is the gradient`() {
        assertEquals(HeroFloor.Gradient, heroFloor(null, null))
        assertEquals(HeroFloor.Gradient, heroFloor(null, "http://img/a.jpg"))
    }
}
