package com.savoo.scclient.compat

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

actual fun squareJpeg(source: ByteArray, size: Int): ByteArray? = runCatching {
    val image = Image.makeFromEncoded(source)
    val side = minOf(image.width, image.height).toFloat()
    val left = (image.width - side) / 2
    val top = (image.height - side) / 2
    val surface = Surface.makeRasterN32Premul(size, size)
    surface.canvas.drawImageRect(
        image,
        Rect.makeXYWH(left, top, side, side),
        Rect.makeWH(size.toFloat(), size.toFloat()),
    )
    surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 85)?.bytes
}.getOrNull()
