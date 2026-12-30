package app.receptor.broker.ui.screens.setup.scenes

import androidx.compose.ui.geometry.Size
import app.receptor.uikit.drawing.Scene
import receptor.core.connect.FirstQuestion

internal object Scenes {
    private val questionSize = Size(160f, 84f)
    private val rowSize = Size(64f, 48f)

    val folder = Scene(rowSize) { PhotoScenes.run { drawFolder() } }
    val picked = Scene(rowSize) { PhotoScenes.run { drawPicked() } }
    val handOver = Scene(questionSize) { HandOverScene.run { draw() } }
    val toBrowser = Scene(questionSize) { HandOverScene.run { drawOnSamePhone() } }
    val alert = Scene(questionSize) { AlertScene.run { draw() } }
    val samePhone = Scene(questionSize) { PhonesScene.run { drawSame() } }
    val twoPhones = Scene(questionSize) { PhonesScene.run { drawTwo() } }

    private val pets = Scene(questionSize) { PetsScene.run { draw() } }
    private val steps = Scene(questionSize) { StepsScene.run { draw() } }
    private val screenTime = Scene(questionSize) { ScreenTimeScene.run { draw() } }

    fun findFor(question: FirstQuestion): Scene? = when (question) {
        FirstQuestion.RECENT_PETS -> pets
        FirstQuestion.RECENT_STEPS -> steps
        FirstQuestion.SCREEN_TIME -> screenTime
        FirstQuestion.HELP_ME_CHOOSE -> null
    }
}
