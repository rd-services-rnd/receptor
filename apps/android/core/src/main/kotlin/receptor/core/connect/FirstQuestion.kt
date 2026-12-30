package receptor.core.connect

import receptor.core.FailureRecorder
import receptor.core.abilities.AbilityId
import receptor.core.agents.PhoneToAsk

enum class FirstQuestion(val key: String, val title: String, val prompt: String, val topic: String, val ability: AbilityId?, val healthType: String? = null, private val toNamedPrompt: (String) -> String) {
    RECENT_PETS("recent_pets", "Find recent photos of cats or dogs in my gallery", "Use Receptor to find recent photos of cats or dogs in my gallery.", "photo", AbilityId.FILES, toNamedPrompt = { "Use Receptor to find recent photos of cats or dogs $it." }),
    RECENT_STEPS("recent_steps", "Have I been hitting 10k steps on average recently?", "Use Receptor to check whether I've been averaging 10,000 steps a day recently.", "steps", AbilityId.HEALTH, "steps", { "Use Receptor to check my step counts $it. Have I been averaging 10,000 steps a day recently?" }),
    SCREEN_TIME("screen_time", "Analyse my screen time and give me tips to reduce it", "Use Receptor to analyse my screen time and give me tips to reduce it.", "screen time", AbilityId.USAGE, toNamedPrompt = { "Use Receptor to analyse screen time $it and give me tips to reduce it." }),
    HELP_ME_CHOOSE("help_me_choose", "Help me choose", "Help me set up Receptor. Ask what I'd like help with, then suggest up to three things I could turn on.", "first", null, toNamedPrompt = { "Help me set up Receptor $it. Ask what I'd like help with, then suggest up to three things I could turn on." }),
    ;

    fun toPrompt(phone: PhoneToAsk): String = if (phone is PhoneToAsk.Named) toNamedPrompt(phone.phrase) else prompt

    companion object {
        fun listOffered(available: Set<AbilityId>): List<FirstQuestion> = entries.filter { it.ability != null && it.ability in available }

        fun parse(stored: String?, recordFailure: FailureRecorder): FirstQuestion? {
            if (stored == null) return null
            return entries.find { it.key == stored } ?: null.also { recordFailure("Unknown first question") }
        }
    }
}
