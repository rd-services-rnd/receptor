package receptor.core.connect

enum class QuestionStep {
    GIVE_ACCESS, CHECK_DAYS, TOO_FEW_DAYS, READY;

    companion object {
        fun decide(question: FirstQuestion?, hasAccess: Boolean, hasEnoughDays: Boolean?): QuestionStep = when {
            question?.ability == null -> READY
            !hasAccess -> GIVE_ACCESS
            question.healthType == null -> READY
            hasEnoughDays == null -> CHECK_DAYS
            hasEnoughDays -> READY
            else -> TOO_FEW_DAYS
        }
    }
}
