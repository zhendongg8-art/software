package com.example.studyflow

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.util.zip.ZipFile

internal object DocumentImport {
    val extensions = setOf("pdf", "docx", "txt", "ppt", "pptx")
    fun extract(context: Context, file: File, extension: String): String {
        val text = when (extension) {
            "txt" -> {
                val bytes = file.readBytes()
                when {
                    bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> bytes.toString(Charsets.UTF_16LE)
                    bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> bytes.toString(Charsets.UTF_16BE)
                    else -> runCatching {
                        Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                            .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                    }.getOrElse { bytes.toString(java.nio.charset.Charset.forName("GB18030")) }
                }.removePrefix("\uFEFF")
            }
            "pdf" -> {
                PDFBoxResourceLoader.init(context)
                PDDocument.load(file).use { document ->
                    require(document.numberOfPages <= 500) { "PDF 页数超过 500 页，请拆分后导入。" }
                    PDFTextStripper().getText(document)
                }
            }
            "docx", "pptx" -> ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().filter {
                    if (extension == "docx") it.name == "word/document.xml" else Regex("ppt/slides/slide[0-9]+\\.xml").matches(it.name)
                }.sortedBy { Regex("[0-9]+").find(it.name)?.value?.toIntOrNull() ?: 0 }.toList()
                require(entries.isNotEmpty()) { "文件没有可读取的正文。" }
                var total = 0L
                entries.joinToString("\n") { entry ->
                    zip.getInputStream(entry).use { input ->
                        val bytes = input.readBytesBounded(4 * 1024 * 1024)
                        total += bytes.size
                        require(total <= 16 * 1024 * 1024) { "解压后的正文过大，请拆分文件。" }
                        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
                        val parser = factory.newPullParser()
                        parser.setInput(bytes.inputStream(), "UTF-8")
                        buildString {
                            var event = parser.eventType
                            while (event != XmlPullParser.END_DOCUMENT) {
                                if (event == XmlPullParser.START_TAG && parser.name == "t") append(parser.nextText())
                                if (event == XmlPullParser.END_TAG && parser.name == "p") append('\n')
                                event = parser.next()
                            }
                        }
                    }
                }
            }
            else -> error("PPT 需要服务端提取。")
        }
        TextCapacity.check(text)
        return text.trim()
    }
}

internal fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= limit) { "文件过大。" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
