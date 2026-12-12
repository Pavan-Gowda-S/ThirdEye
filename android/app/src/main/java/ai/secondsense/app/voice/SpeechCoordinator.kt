package ai.secondsense.app.voice

/**
 * Coordinates all spoken TTS output so multiple subsystems (hazards, walking chatter,
 * background OCR/face cues, and direct user Q&A) never talk over each other or pile up
 * out of order.
 */
enum class SpeechPriority {
    /** Drop-off confirmed, emergency panic, blocked camera. Always interrupts. */
    CRITICAL_HAZARD,
    /** Direct reply to user tap/voice command ("what's ahead", Q&A, help, read-now). */
    USER_RESPONSE,
    /** Periodic / event-based walking-mode obstacle callouts. */
    NAVIGATION_ALERT,
    /** Background OCR sign readouts and "person facing you" cues. */
    PASSIVE_AUX,
}

enum class SpeechAction {
    FLUSH_AND_SPEAK,
    QUEUE_AND_SPEAK,
    DROP,
}

class SpeechCoordinator(
    private val userHoldMs: Long = 3_000L,
    private val passiveGapMs: Long = 2_500L,
) {
    @Volatile var voiceSessionActive: Boolean = false
    @Volatile private var userHoldUntilMs: Long = 0L
    @Volatile private var lastPassiveAtMs: Long = 0L

    fun decide(
        priority: SpeechPriority,
        isTtsSpeaking: Boolean,
        nowMs: Long,
    ): SpeechAction {
        return when (priority) {
            SpeechPriority.CRITICAL_HAZARD -> {
                if (voiceSessionActive) {
                    // Even during listening, a confirmed drop-off hazard must warn the user.
                    SpeechAction.FLUSH_AND_SPEAK
                } else {
                    SpeechAction.FLUSH_AND_SPEAK
                }
            }
            SpeechPriority.USER_RESPONSE -> {
                userHoldUntilMs = nowMs + userHoldMs
                SpeechAction.FLUSH_AND_SPEAK
            }
            SpeechPriority.NAVIGATION_ALERT -> {
                if (voiceSessionActive || nowMs < userHoldUntilMs || isTtsSpeaking) {
                    SpeechAction.DROP
                } else if (lastPassiveAtMs > 0L && nowMs - lastPassiveAtMs < passiveGapMs) {
                    SpeechAction.DROP
                } else {
                    lastPassiveAtMs = nowMs
                    SpeechAction.FLUSH_AND_SPEAK
                }
            }
            SpeechPriority.PASSIVE_AUX -> {
                if (voiceSessionActive || nowMs < userHoldUntilMs || isTtsSpeaking) {
                    SpeechAction.DROP
                } else if (lastPassiveAtMs > 0L && nowMs - lastPassiveAtMs < passiveGapMs) {
                    SpeechAction.DROP
                } else {
                    lastPassiveAtMs = nowMs
                    SpeechAction.QUEUE_AND_SPEAK
                }
            }
        }
    }

    fun reset() {
        voiceSessionActive = false
        userHoldUntilMs = 0L
        lastPassiveAtMs = 0L
    }
}
