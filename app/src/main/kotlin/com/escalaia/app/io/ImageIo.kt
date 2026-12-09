package com.escalaia.app.io

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.escalaia.core.PixelImage

enum class ExportFormat(val extension: String, val mime: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
    WEBP("webp", "image/webp"),
}

fun PixelImage.toBitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

object ImageIo {
    private const val MAX_SOURCE_PIXELS = 12_000_000L

    private val metadataTags = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    )
    private val locationTags = listOf(
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    )

    /** MVP trabalha em sRGB 8 bits: wide-color e HDR (gainmap) são convertidos. */
    fun decode(context: Context, uri: Uri): PixelImage {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val pixels = info.size.width.toLong() * info.size.height
            require(pixels <= MAX_SOURCE_PIXELS) { "Imagem acima de 12 MP ainda não é suportada" }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        val out = PixelImage(argb.width, argb.height)
        argb.getPixels(out.pixels, 0, argb.width, 0, 0, argb.width, argb.height)
        return out
    }

    /** Salva em Pictures/EscalaIA sem pedir permissão de armazenamento (MediaStore). */
    fun save(
        context: Context,
        image: PixelImage,
        source: Uri,
        format: ExportFormat,
        keepMetadata: Boolean,
        stripLocation: Boolean,
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "escalaia_${System.currentTimeMillis()}.${format.extension}")
            put(MediaStore.Images.Media.MIME_TYPE, format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/EscalaIA")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Não foi possível criar o arquivo")
        try {
            val bitmap = image.toBitmap()
            resolver.openOutputStream(target)!!.use { stream ->
                @Suppress("DEPRECATION")
                val compress = when (format) {
                    ExportFormat.PNG -> Bitmap.CompressFormat.PNG
                    ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
                    ExportFormat.WEBP ->
                        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                        else Bitmap.CompressFormat.WEBP
                }
                check(bitmap.compress(compress, 95, stream)) { "Falha ao codificar" }
            }
            bitmap.recycle()
            if (keepMetadata) copyMetadata(context, source, target, stripLocation)
            resolver.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return target
        } catch (e: Throwable) {
            resolver.delete(target, null, null)
            throw e
        }
    }

    private fun copyMetadata(context: Context, from: Uri, to: Uri, stripLocation: Boolean) {
        val resolver = context.contentResolver
        val original = resolver.openInputStream(from)?.use { ExifInterface(it) } ?: return
        resolver.openFileDescriptor(to, "rw")?.use { descriptor ->
            val result = ExifInterface(descriptor.fileDescriptor)
            val tags = if (stripLocation) metadataTags else metadataTags + locationTags
            tags.forEach { tag -> original.getAttribute(tag)?.let { result.setAttribute(tag, it) } }
            // ImageDecoder já aplicou a rotação aos pixels.
            result.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            result.saveAttributes()
        }
    }
}
