package app.receptor.broker.gallery

import androidx.compose.runtime.Composable

class GalleryPage(val name: String, private val draw: @Composable () -> Unit) {
    @Composable
    fun Content() = draw()
}

object GalleryPages {
    val screens: List<GalleryPage> = listScreenPages()
    val all: List<GalleryPage> = listKitPages() + listSetupPages() + listStatePages() + listSheetPages() + listCustomPages() + listItemPages() + listModulePages() + listProblemPages() + listAgentPhonesPages() + screens

    fun get(name: String): GalleryPage = requireNotNull(all.firstOrNull { it.name == name }) { "No gallery page is called $name" }
}
