package receptor.server.files

import receptor.shell.ImageCodec
import receptor.shell.RenderedImage
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import javax.imageio.ImageIO

object JvmImageCodec : ImageCodec {
    override fun render(channel: FileChannel, maxPx: Int, crop: IntArray?): RenderedImage? {
        val src = ImageIO.read(Channels.newInputStream(channel.position(0))) ?: return null
        val region = crop?.let { c ->
            val x = c[0].coerceIn(0, src.width - 1); val y = c[1].coerceIn(0, src.height - 1)
            src.getSubimage(x, y, c[2].coerceIn(1, src.width - x), c[3].coerceIn(1, src.height - y))
        } ?: src
        val scale = minOf(1.0, maxPx.toDouble() / maxOf(region.width, region.height))
        val w = maxOf(1, (region.width * scale).toInt()); val h = maxOf(1, (region.height * scale).toInt())
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(region, 0, 0, w, h, null)
        g.dispose()
        val bytes = ByteArrayOutputStream().also { ImageIO.write(out, "jpeg", it) }.toByteArray()
        return RenderedImage(bytes, "image/jpeg", w, h, src.width, src.height)
    }
}
