package com.ivan.ai.llm

import com.ivan.ai.R

/** Live assistant activity shown directly below the latest user message. */
enum class AssistantPhase(
    val icon: String,
    val labelRes: Int
) {
    IDLE("", 0),
    THINKING("🧠", R.string.assistant_phase_thinking),
    SEARCHING("🔎", R.string.assistant_phase_searching),
    READING_SITE("📖", R.string.assistant_phase_reading_site),
    WRITING("✍️", R.string.assistant_phase_writing),
    SPEAKING("🗣️", R.string.assistant_phase_speaking)
}
