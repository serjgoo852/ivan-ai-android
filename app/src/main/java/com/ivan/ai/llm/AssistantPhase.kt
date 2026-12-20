package com.ivan.ai.llm

/** Observable assistant work phases; emitted by the component that owns each operation. */
enum class AssistantPhase(val label: String) {
    IDLE("Ожидаю"),
    THINKING("Думаю…"),
    SEARCHING("Ищу в сети…"),
    READING_SITE("Читаю сайт…"),
    WRITING("Пишу…"),
    SPEAKING("Говорю")
}
