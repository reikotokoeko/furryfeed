package com.example.furryfeed.data

/**
 * Жёсткий фильтр контента с несовершеннолетними персонажами.
 * Применяется ко всем источникам и в настройках не отключается.
 */
object MinorFilter {
    private val blockedTags = setOf(
        "young", "cub", "loli", "lolicon", "shota", "shotacon", "toddlercon", "toddler",
        "child", "children", "underage", "young_anthro", "young_feral", "young_human",
        "teenager", "teen", "infant", "baby", "kid", "preteen", "minor", "juvenile",
    )

    private val blockedText = Regex(
        "\\b(cub|cubs|loli|lolicon|shota|shotacon|toddlercon|toddler|underage|minor|minors|" +
            "child|children|kid|kids|preteen|teenager|infant|juvenile)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun blocked(tags: Collection<String>, text: String?): Boolean {
        if (tags.any { it.lowercase() in blockedTags }) return true
        return text != null && blockedText.containsMatchIn(text)
    }

    /** Личный чёрный список пользователя: по тегам и по отдельным словам в подписи. */
    fun blockedByUser(item: VideoItem, blacklist: Set<String>): Boolean {
        if (blacklist.isEmpty()) return false
        val tags = item.tags.map { it.lowercase() }
        val text = item.caption?.lowercase().orEmpty()
        return blacklist.any { word ->
            word in tags || (text.isNotEmpty() && Regex("\\b${Regex.escape(word)}\\b").containsMatchIn(text))
        }
    }
}
