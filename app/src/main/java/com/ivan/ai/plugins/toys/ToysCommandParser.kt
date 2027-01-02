package com.ivan.ai.plugins.toys

import java.util.Locale

object ToysCommandParser {
    fun looksLikeGameRequest(text: String): Boolean {
        val value = text.lowercase(Locale.ROOT)
        val spider = value.contains("паук") || value.contains("spider") ||
            value.contains("п-сеанс-паук") || value.contains("п сеанс паук") ||
            value.contains("пасьянс-паук") || value.contains("пасьянс паук")
        return spider || value.contains("тетрис") || value.contains("tetris") ||
            (value.contains("волк") && (value.contains("яйц") || value.contains("игр"))) ||
            value.contains("игрушк") || value.contains("запусти игру") || value.contains("открой игру") || value.contains("сыграть") || value.contains("играть") || value.contains("play a game") || (value.contains("wolf") && value.contains("egg"))
    }
    fun gameId(text: String): String {
        val value = text.lowercase(Locale.ROOT)
        return when {
            value.contains("паук") || value.contains("spider") || value.contains("п-сеанс-паук") || value.contains("п сеанс паук") -> "spider_solitaire"
            value.contains("тетрис") || value.contains("tetris") -> "tetris"
            else -> "wolf_eggs"
        }
    }
}
