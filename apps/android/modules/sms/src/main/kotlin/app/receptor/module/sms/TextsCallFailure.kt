package app.receptor.module.sms

import receptor.core.modules.texts.TextsRefusal

internal class TextsCallFailure(val refusal: TextsRefusal, cause: Throwable? = null) : RuntimeException(cause)
