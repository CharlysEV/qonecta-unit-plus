package com.andrerinas.openheadunit.aap

import android.media.AudioAttributes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPromptFocusPolicyTest {

    @Test
    fun callsRingtonesAndAssistantsSilenceTheMusic() {
        assertTrue(AapAudio.requiresSilence(AudioAttributes.USAGE_VOICE_COMMUNICATION))
        assertTrue(AapAudio.requiresSilence(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING))
        assertTrue(AapAudio.requiresSilence(AudioAttributes.USAGE_NOTIFICATION_RINGTONE))
        assertTrue(AapAudio.requiresSilence(AudioAttributes.USAGE_ASSISTANT))
    }

    @Test
    fun carPromptsOnlyDuckTheMusic() {
        assertFalse(AapAudio.requiresSilence(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE))
        assertFalse(AapAudio.requiresSilence(AudioAttributes.USAGE_NOTIFICATION))
        assertFalse(AapAudio.requiresSilence(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION))
        assertFalse(AapAudio.requiresSilence(AudioAttributes.USAGE_MEDIA))
    }
}
