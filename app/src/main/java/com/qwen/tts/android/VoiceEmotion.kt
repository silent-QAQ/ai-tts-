package com.qwen.tts.android

internal data class Mood(val id: String, val label: String, val file: String, val temperature: Float = 0f)

internal data class BuiltInVoice(
    val id: String, val name: String, val model: String, val baseline: String, val moods: List<Mood>,
    val preference: String = id,
) {
    val subtitle get() = if (moods.size > 1) "智能情绪 · ${moods.size} 种预设" else "内置音色"

    fun resolve(text: String, requested: String?): VoiceSelection? {
        val mood = if (requested == null || requested == "auto") {
            val target = if (moods.size == 1) baseline else detectMood(id, text) ?: baseline
            moods.first { it.id == target }
        } else moods.find { it.id == requested || it.label == requested } ?: return null
        val source = if (id == "feiyu") feiyuVoices.first { it.baseline == mood.id } else this
        return VoiceSelection(source, mood)
    }
}

internal data class VoiceSelection(val voice: BuiltInVoice, val mood: Mood) {
    val id get() = voice.id
    val file get() = mood.file
    val name get() = if (voice.moods.size == 1) voice.name else "${voice.name} · ${mood.label}"
}

private val feiyuVoices = listOf(
    BuiltInVoice("feiyu-cute-test", "肥鱼可爱", "dafeiyu-1.2-tts-lively", "lively",
        listOf(Mood("lively", "可爱", "cute_N01.wav")), "lively"),
    BuiltInVoice("feiyu-gentle", "肥鱼温柔", "dafeiyu-1.2-tts", "gentle",
        listOf(Mood("gentle", "温柔", "gentle_N10.wav")), "gentle"),
)
private val feiyuAuto = BuiltInVoice("feiyu", "肥鱼", "dafeiyu-1.2-tts", "gentle",
    feiyuVoices.flatMap { it.moods })
internal val roles = listOf(feiyuAuto) + packVoices
internal val builtInVoices = feiyuVoices + roles

internal data class SpeechModel(
    val role: BuiltInVoice, val fixed: Mood?, val defaultId: String, val preference: String,
) {
    val label get() = fixed?.label ?: "自动选择"
    val legacyId get() = if (fixed == null && role !== feiyuAuto) role.model else null
    val moods get() = fixed?.let { listOf(it) } ?: role.moods

    fun select(text: String, emotion: String): VoiceSelection? {
        if (fixed == null) return role.resolve(text, emotion)
        if (emotion != "auto" && emotion != fixed.id && emotion != fixed.label) return null
        return role.resolve(text, fixed.id)
    }
}

internal val speechModels = roles.flatMap { role ->
    val auto = SpeechModel(role, null, "${role.model}-auto", role.preference)
    listOf(auto) + role.moods.map { mood ->
        if (role === feiyuAuto) {
            val original = feiyuVoices.first { it.baseline == mood.id }
            SpeechModel(role, mood, original.model, original.preference)
        } else {
            SpeechModel(role, mood, "${role.model}-${mood.id.replace('_', '-')}", "${role.id}.${mood.id}")
        }
    }
}

private class Cue(
    val weight: Int, pattern: String, gemini: String, claude: String, deepseek: String,
    gpt: String, grok: String, qwen: String, feiyu: String = "gentle",
) {
    val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    val choices = mapOf("gemini" to gemini, "claude" to claude, "deepseek" to deepseek,
        "gpt" to gpt, "grok" to grok, "qwen" to qwen, "feiyu" to feiyu)
}

private val cues = listOf(
    Cue(9, "别难过|不要难过|别哭|别伤心|别担心|别怕|没关系|没事的|放心吧|我陪你|陪着你|我在呢|辛苦了|抱抱你|会好起来|别生气|不要生气|别害怕",
        "bright_intro", "soft_warm_intimate", "soft_melancholic", "gentle_sincere", "warm_earnest", "calm_deep"),
    Cue(9, "求求|别离开|别走|不要走|不要离开|别丢下|别抛弃|别忘了我|留下来|求你了|拜托你",
        "crying_pleading", "wistful_fragile", "meek_plead", "melancholy_farewell", "heartbroken_cry", "fragile_trailing"),
    Cue(8, "气死|生气|愤怒|发火|受够|滚开|闭嘴|太过分|可恶|混蛋|讨厌你|烦死|忍无可忍|不可饶恕|😡|🤬|angry",
        "banter_sarcasm", "cold_jealous", "panic_beg", "proud_aloof", "explosive_rage", "tsundere_snap"),
    Cue(8, "不开心|不快乐|不高兴|难过|委屈|伤心|难受|悲伤|绝望|失望|心碎|孤独|寂寞|想哭|哭了|好痛|眼泪|心痛|呜呜|😭|😢|💔|\\bsad\\b",
        "crying_pleading", "wistful_fragile", "soft_melancholic", "melancholy_farewell", "choked_fragile", "cold_hurt"),
    Cue(8, "为什么这样|怎么能这样|凭什么|冤枉|不是我的错|明明是你|我才没有|你骗我",
        "crying_anguish", "wistful_fragile", "meek_plead", "proud_aloof", "tearful_defiant", "playful_rival"),
    Cue(8, "吃醋|为什么和她|为什么和他|别的女生|别的男生|你和她|你和他|你居然",
        "yandere_tease", "cold_jealous", "sweet_yandere", "dry_sarcasm", "angry_jealous", "tsundere_snap"),
    Cue(8, "只属于|只能是我|不许离开|只能喜欢|只准看|独占|逃不掉|别想逃",
        "possessive_fervent", "whisper_possessive", "sweet_yandere", "cool_possessive", "angry_jealous", "tender_possessive"),
    Cue(8, "悄悄|秘密|小声|轻声|嘘|靠近一点|别出声|耳边",
        "fragile_request", "whisper_close", "hushed_secret", "playful_flirt", "casual_tsundere", "calm_deep"),
    Cue(7, "开心|高兴|幸福|快乐|太棒|太好|太赞|太厉害|好耶|好棒|好开心|惊喜|恭喜|祝贺|成功了|赢了|万岁|太酷|太爽|激动|哈哈|好消息|庆祝|🎉|🥳|😄|happy|hooray",
        "bright_happy", "warm_sweet", "excited_cheer", "relaxed_casual", "hyped_chaotic", "casual_cute", "lively"),
    Cue(7, "对不起|抱歉|我错了|原谅|不好意思|请再给|能不能再|请求你|sorry",
        "fragile_request", "wistful_fragile", "meek_plead", "gentle_sincere", "choked_fragile", "fragile_trailing"),
    Cue(7, "再见|告别|永别|舍不得|后会有期|遗憾|保重|我该走了|再也不见|goodbye",
        "fragile_request", "bittersweet_calm", "soft_melancholic", "melancholy_farewell", "restrained_goodbye", "fragile_trailing"),
    Cue(8, "笑着说再见|假装没事|我没事.*再见",
        "fragile_request", "masked_loss", "soft_melancholic", "melancholy_farewell", "restrained_goodbye", "fragile_trailing"),
    Cue(7, "喜欢你|想你|爱你|想见你|心动|亲爱的|宝贝|亲亲|抱抱我|想抱你|爱上|❤️|🥰|love you",
        "yandere_tease", "soft_warm_intimate", "soft_clingy", "playful_flirt", "warm_earnest", "tender_possessive"),
    Cue(7, "救命|快跑|危险|来不及|糟糕|怎么办|吓死|害怕|慌了|完蛋|赶紧",
        "playful_tease", "calm_serious", "panic_beg", "calm_rational", "fiery_tease", "tsundere_snap"),
    Cue(6, "加油|你可以的|相信你|别放弃|坚持住|你能行|你真棒|做得好|谢谢|感谢|辛苦啦",
        "bright_happy", "warm_sweet", "excited_cheer", "gentle_sincere", "warm_earnest", "resolute_pride", "lively"),
    Cue(6, "晚安|早点睡|休息吧|好梦|睡吧|夜深了|照顾好自己|good night",
        "bright_intro", "soft_warm_intimate", "soft_melancholic", "gentle_sincere", "casual_tsundere", "casual_cute"),
    Cue(6, "我才不是|才不想|才不喜欢|哼|勉为其难|才不要|好不好嘛|人家只是|撒娇|赖床",
        "pout_whine", "elegant_tease", "lazy_cozy", "playful_flirt", "casual_tsundere", "guarded_affection", "lively"),
    Cue(6, "厉害吧|夸夸我|多亏了我|果然是我|我最棒|我就知道|得意|被我发现",
        "proud_cheeky", "elegant_tease", "sweet_cheerful", "dry_flirt", "smug_tease", "smug_conversational", "lively"),
    Cue(6, "交给我|我保证|我一定|我决定|我发誓|绝不|决心|我宣布|不服输",
        "proud_energetic", "calm_serious", "excited_cheer", "composed_intro", "bold_intro", "resolute_pride", "lively"),
    Cue(6, "不服|就凭你|你也配|休想|少来|别胡说|胡说八道|谁稀罕|不可能输",
        "banter_sarcasm", "cold_jealous", "sweet_yandere", "proud_aloof", "banter_sharp", "fierce_pride"),
    Cue(5, "呵呵|可真行|真有你的|真是个天才|搞笑|离谱|笑死|吐槽",
        "banter_sarcasm", "elegant_tease", "sweet_cheerful", "dry_sarcasm", "banter_sharp", "playful_rival"),
    Cue(5, "嘿嘿|嘻嘻|逗你|开玩笑|猜猜|你猜|笨蛋|害羞|调皮|来玩",
        "playful_tease", "elegant_tease", "sweet_cheerful", "playful_flirt", "banter_playful", "playful_rival", "lively"),
    Cue(4, "首先|其次|原理|步骤|例如|分析|说明|结论|注意事项|教程|请注意|具体来说|原因是|研究表明",
        "bright_intro", "calm_serious", "cute_intro", "calm_rational", "bold_intro", "calm_deep"),
    Cue(3, "你好|大家好|早安|早上好|晚上好|欢迎|初次见面|嗨|hello",
        "bright_intro", "gentle_intro", "cute_intro", "relaxed_casual", "bold_intro", "playful_smug", "lively"),
    Cue(2, "怎么会|真的假的|什么情况|不会吧|为什么|[?？]",
        "playful_tease", "gentle_intro", "sweet_cheerful", "calm_rational", "fiery_tease", "casual_cute"),
    Cue(1, "[！!]{2,}",
        "bright_happy", "warm_sweet", "excited_cheer", "relaxed_casual", "hyped_chaotic", "playful_smug", "lively"),
)

private val pivot = Regex("但是|可是|然而|不过|却|但我")
private val neutralized = Regex("(?:并不|没有|不再|一点也不|一点都不|没|不)(?:很|太|会|再)?(?:生气|难过|伤心|害怕|紧张|喜欢你|爱你|想你|讨厌你)")
private val unhappy = Regex("(?:并不|没有|一点也不|一点都不|没|不)(?:很|太|怎么|那么)?(?:开心|快乐|高兴)")

private fun detectMood(voice: String, text: String): String? {
    val normalized = text.replace(unhappy, "不开心").replace(neutralized, " ")
    val turn = pivot.findAll(normalized).lastOrNull()?.range?.last ?: -1
    var best = 0
    var choice: String? = null
    for (cue in cues) {
        val matches = cue.regex.findAll(normalized).iterator()
        if (!matches.hasNext()) continue
        var score = cue.weight
        var last = matches.next()
        while (matches.hasNext()) {
            last = matches.next()
            if (score < cue.weight + 2 && cue.weight > 2) score++
        }
        if (turn >= 0 && last.range.first > turn && cue.weight >= 4) score += 4
        if (score > best) {
            best = score
            choice = cue.choices.getValue(voice)
        }
    }
    return choice
}
