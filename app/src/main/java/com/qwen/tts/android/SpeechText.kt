package com.qwen.tts.android

// Restrict bracketed matches to short, face-shaped strings; keep prose and ordinary parentheses.
private val framedFace = Regex(
    """[（(][ \t]*[ノヽヾ乁ლづっつ╯╰\\/]?[ \t]*(?:[TtQqOoUu][_.﹏ωД][TtQqOoUu]|[^\p{L}\p{N}\s()（）]{0,7}[\^＞＜><•●○◕ಥಠ눈¬´｀ﾟ°￣≧≦][^\p{L}\p{N}\s()（）]{0,5}[_.ω•﹏Д∀▽益口皿ロ][^\p{L}\p{N}\s()（）]{0,5}[\^＞＜><•●○◕ಥಠ눈¬´｀ﾟ°￣≧≦][^\p{L}\p{N}\s()（）]{0,7})[ \t]*[)）](?:[ノヽヾ╯づっつ\\/]+)?"""
)
private val plainFace = Regex(
    """(?<![A-Za-z0-9:/])(?:[:;=8][-^']?[)(DPpOo/|](?![A-Za-z0-9/])|[xX][dD](?![A-Za-z0-9])|[TQO][_.﹏][TQO](?![A-Za-z0-9])|[TQ]A[TQ](?![A-Za-z0-9])|\^[_.]?\^|[>＞][_.﹏][<＜])"""
)
private val emoji = Regex(
    """(?:[0-9#*]\uFE0F?\u20E3|[©®™\u2190-\u2BFF]\uFE0F|[\u2600-\u26FF\u2700-\u27BF\x{1F300}-\x{1FAFF}]|[\x{1F1E6}-\x{1F1FF}]|[\uFE0F\u200D\x{E0020}-\x{E007F}])+"""
)
private val gapBeforePunctuation = Regex("""[ \t]+(?=[，。！？、；：,.;!?])""")
private val repeatedSpaces = Regex("""[ \t]{2,}""")

internal fun spokenText(text: String): String =
    repeatedSpaces.replace(gapBeforePunctuation.replace(
        emoji.replace(plainFace.replace(framedFace.replace(text, " "), " "), " "), ""
    ), " ").trim().takeIf { value -> value.codePoints().anyMatch(Character::isLetterOrDigit) }.orEmpty()
