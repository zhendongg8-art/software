package com.example.studyflow

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import org.junit.Assume.assumeTrue
import org.junit.Before

/** Explicitly invoked real-device diagnosis, using saved settings and synthetic content only. */
class PhoneAiDiagnosticsTest {
    @Before fun requireExplicitDiagnosticRun() {
        assumeTrue("仅在显式真机诊断时执行", InstrumentationRegistry.getArguments().getString("phoneAiDiagnostics") == "true")
    }
    @Test fun repairCredentialFromPrivateOneTimeInput() = runBlocking {
        assumeTrue("未请求修复凭据", InstrumentationRegistry.getArguments().getString("repairCredential") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.noBackupFilesDir, "one-time-qa-key")
        val replacement = file.readText().trim()
        check(file.delete())
        val secure = SecureSettings(context)
        val result = AliyunAi().chat(secure.settings(), replacement, "只回答连接成功。", "配置修复检查，不含学习资料。")
        assertTrue(result.isNotBlank())
        secure.save(secure.settings(), replacement)
        assertTrue(secure.apiKey() == replacement)
    }
    @Test fun savedCredentialMatchesKnownWorkingConfiguration() {
        val expected = InstrumentationRegistry.getArguments().getString("expectedKeyHash")
        assumeTrue("未指定比对指纹，仅执行请求测试", expected != null)
        val key = SecureSettings(InstrumentationRegistry.getInstrumentation().targetContext).apiKey()
        val actual = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        println("[PHONE-AI] key_matches_working=${actual == expected} embedded_whitespace=${key.any { it.isWhitespace() }} ascii_only=${key.all { it.code in 33..126 }}")
        assertTrue("手机密钥与已测通的配置不一致", actual == expected)
    }
    @Test fun savedTextModelMustReturnVisibleOutput() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val secure = SecureSettings(context)
        val start = System.currentTimeMillis()
        val result = AliyunAi().chat(secure.settings(), secure.apiKey(), "只回答连接成功。", "连接检查，不含学习资料。")
        println("[PHONE-AI] text elapsed_ms=${System.currentTimeMillis() - start} output_present=${result.isNotBlank()}")
        assertTrue("手机已保存的文本模型配置未产生输出", result.isNotBlank())
    }
    @Test fun savedVisionModelMustRecognizeSyntheticImage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val secure = SecureSettings(context)
        val file = File(context.cacheDir, "phone-ai-diagnostic.png")
        val bitmap = Bitmap.createBitmap(900, 250, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(Color.WHITE); drawText("StudyFlow 2 + 3 = 5", 30f, 140f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 62f }) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        try {
            val start = System.currentTimeMillis()
            val result = AliyunAi().chat(secure.settings(), secure.apiKey(), "只转录图片原文，不解释。", "转录测试图片。", file)
            println("[PHONE-AI] vision elapsed_ms=${System.currentTimeMillis() - start} output_present=${result.isNotBlank()}")
            assertTrue("手机已保存的视觉模型未正确返回识别文字", result.contains("StudyFlow", true))
        } finally { file.delete() }
    }
}
