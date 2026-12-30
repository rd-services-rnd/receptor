package receptor.core.connect

data class DaysCheck(val visit: Int, val hasEnough: Boolean) {
    fun findAnswer(visit: Int): Boolean? = hasEnough.takeIf { hasEnough || this.visit == visit }
}

enum class QuestionStep {
    GIVE_ACCESS, CHECK_DAYS, TOO_FEW_DAYS, READY;

    companion object {
        fun decide(question: FirstQuestion?, hasAccess: Boolean, days: DaysCheck?, visit: Int): QuestionStep = when {
            question?.ability == null -> READY
            !hasAccess -> GIVE_ACCESS
            question.healthType == null -> READY
            else -> when (days?.findAnswer(visit)) {
                null -> CHECK_DAYS
                true -> READY
                false -> TOO_FEW_DAYS
            }
        }
    }
}
