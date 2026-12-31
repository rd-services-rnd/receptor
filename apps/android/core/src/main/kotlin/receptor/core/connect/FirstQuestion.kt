package receptor.core.connect

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import receptor.core.abilities.AbilityId
import receptor.core.agents.PhoneToAsk

@Serializable
enum class FirstQuestion(val title: String, val prompt: String, val ability: AbilityId?, val healthType: String? = null, private val toNamedPrompt: (String) -> String) {
    @SerialName("recent_pets")
    RECENT_PETS("Find recent photos of cats or dogs in my gallery", "Use Receptor to find recent photos of cats or dogs in my gallery.", AbilityId.FILES, toNamedPrompt = { "Use Receptor to find recent photos of cats or dogs $it." }),
    @SerialName("recent_steps")
    RECENT_STEPS("Have I been hitting 10k steps on average recently?", "Use Receptor to check whether I've been averaging 10,000 steps a day recently.", AbilityId.HEALTH, "steps", { "Use Receptor to check my step counts $it. Have I been averaging 10,000 steps a day recently?" }),
    @SerialName("screen_time")
    SCREEN_TIME("Analyse my screen time and give me tips to reduce it", "Use Receptor to analyse my screen time and give me tips to reduce it.", AbilityId.USAGE, toNamedPrompt = { "Use Receptor to analyse screen time $it and give me tips to reduce it." }),
    @SerialName("help_me_choose")
    HELP_ME_CHOOSE("Help me choose", "Help me set up Receptor. Ask what I'd like help with, then suggest up to three things I could turn on.", null, toNamedPrompt = { "Help me set up Receptor $it. Ask what I'd like help with, then suggest up to three things I could turn on." }),
    ;

    fun toPrompt(phone: PhoneToAsk): String = if (phone is PhoneToAsk.Named) toNamedPrompt(phone.phrase) else prompt

    companion object {
        fun listOffered(available: Set<AbilityId>): List<FirstQuestion> = entries.filter { it.ability != null && it.ability in available }
    }
}
