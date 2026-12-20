package com.chiyin.carmusic.ui.theme

import com.chiyin.carmusic.data.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class SkinTest {
    @Test
    fun fromId_recognizesAllBuiltInSkins() {
        assertEquals(Skin.DARK, Skin.fromId(SettingsRepository.SKIN_DARK))
        assertEquals(Skin.LIGHT, Skin.fromId(SettingsRepository.SKIN_LIGHT))
        assertEquals(Skin.SAKURA, Skin.fromId(SettingsRepository.SKIN_SAKURA))
        assertEquals(Skin.OCEAN, Skin.fromId(SettingsRepository.SKIN_OCEAN))
        assertEquals(Skin.FOREST, Skin.fromId(SettingsRepository.SKIN_FOREST))
    }

    @Test
    fun defaultSkinIdRemainsDark() {
        assertEquals(SettingsRepository.SKIN_DARK, Skin.DARK.id)
    }

    @Test
    fun next_cyclesThroughAllSkinsAndKeepsDarkAsDefaultAnchor() {
        assertEquals(Skin.LIGHT, Skin.DARK.next())
        assertEquals(Skin.SAKURA, Skin.LIGHT.next())
        assertEquals(Skin.OCEAN, Skin.SAKURA.next())
        assertEquals(Skin.FOREST, Skin.OCEAN.next())
        assertEquals(Skin.DARK, Skin.FOREST.next())
    }
}
