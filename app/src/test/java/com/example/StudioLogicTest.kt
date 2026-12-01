package com.example

import com.example.media.AudioProcessor
import com.example.model.ScenePlan
import com.example.model.StoryCharacter
import com.example.model.StoryPlan
import com.example.model.StudioConstants
import com.example.model.StyleConfig
import com.example.model.finalPrompt
import com.example.model.speechWeights
import com.example.model.wordsOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioLogicTest {

    @Test
    fun `speechWeights applies punctuation pauses`() {
        val (words, weights) = speechWeights("Halo, dunia! Apa kabar?")
        assertEquals(4, words.size)
        assertEquals(4, wordsOf("Halo, dunia! Apa kabar?"))
        assertTrue(weights[0] < weights[1])
        assertTrue(weights[3] > weights[2])
    }

    @Test
    fun `finalPrompt preserves character consistency and style`() {
        val plan = StoryPlan(
            title = "Penjaga Mercusuar",
            theme = "melankolis",
            style = StyleConfig(
                key = "storybook",
                prompt = StudioConstants.IMG_STYLES["storybook"]!!.prompt,
                extra = "deep blue and amber"
            ),
            characters = listOf(StoryCharacter("Pak Tua", "old man in yellow raincoat")),
            scenes = listOf(
                ScenePlan(
                    id = 1,
                    title = "Malam Badai",
                    narration = "Lampu mercusuar terus menyala menembus kabut.",
                    headline = "Malam *penuh harap*",
                    imagePrompt = "Old lighthouse keeper looking at stormy sea",
                    characters = listOf("Pak Tua"),
                    fx = listOf("rain", "lightning"),
                    grade = "night"
                )
            )
        )

        val prompt = finalPrompt(plan, plan.scenes.first())
        assertTrue(prompt.contains("Pak Tua: old man in yellow raincoat"))
        assertTrue(prompt.contains("deep blue and amber"))
        assertTrue(prompt.contains("watercolor children's storybook"))
        assertTrue(prompt.contains("no text, no letters, no watermark"))
    }

    @Test
    fun `tts voices and theme styles are complete`() {
        assertEquals(setOf("female", "male"), StudioConstants.TTS_VOICES.keys)
        assertEquals("Perempuan", StudioConstants.TTS_VOICES["female"]?.first)
        assertEquals("Laki-laki", StudioConstants.TTS_VOICES["male"]?.first)
        StudioConstants.THEMES.keys.forEach { themeKey ->
            assertTrue(
                "Missing voice style for $themeKey",
                !StudioConstants.THEME_VOICE_STYLES[themeKey].isNullOrBlank()
            )
        }
    }

    @Test
    fun `wrapPcmAsWav produces valid RIFF header`() {
        val pcm = ByteArray(4800) { (it % 127).toByte() }
        val wav = AudioProcessor.wrapPcmAsWav(pcm, sampleRate = 24000, channels = 1, bitsPerSample = 16)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }
}
