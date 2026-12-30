package com.example.studyflow

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.util.Base64
import android.webkit.WebView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import com.example.studyflow.ui.theme.StudyFlowTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class VideoNetworkTest {
    @get:Rule val ui = createComposeRule()

    @Test fun realCourseSearchOpensPlayerAndExplainsPublicCaptions() {
        val arguments = InstrumentationRegistry.getArguments()
        val endpoint = arguments.getString("videoEndpoint").orEmpty()
        assumeTrue(endpoint.isNotBlank())
        val oldTls = HttpsURLConnection.getDefaultSSLSocketFactory()
        arguments.getString("videoCert")?.let { publicCertificate ->
            val cert = Base64.decode(publicCertificate, Base64.DEFAULT).inputStream().use {
                CertificateFactory.getInstance("X.509").generateCertificate(it)
            }
            val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null)
                val platform = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
                platform.trustManagers.filterIsInstance<X509TrustManager>().flatMap { it.acceptedIssuers.toList() }
                    .forEachIndexed { index, issuer -> setCertificateEntry("platform-$index", issuer) }
                setCertificateEntry("test-server", cert)
            }
            val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
            HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply {
                init(null, managers.trustManagers, null)
            }.socketFactory)
        }
        val runner = InstrumentationRegistry.getInstrumentation()
        val context = runner.targetContext
        val directory = File(context.cacheDir, "video-test-${newId()}").apply { mkdirs() }
        val prefs = "video-test-${newId()}"
        val app = object : Application() {
            override fun getFilesDir() = directory
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(prefs, mode)
        }
        val models = ViewModelStore()
        val original = runner.addMonitor(IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("https")
            addCategory(Intent.CATEGORY_BROWSABLE)
        }, null, true)
        try {
            val username = "video_${newId().take(8)}"
            val course = Course(name = "算法入门")
            val material = Material(text = "只用于本机测试的合成材料", title = "测试笔记", courseId = course.id,
                chapter = "搜索", knowledge = "binary search")
            runBlocking {
                val session = WorkspaceApi().signIn(endpoint, username, "device video test only", "emulator", "$username@example.test")
                SecureSettings(app).saveAccountSession(session)
                val store = LocalStore(app)
                store.selectAccount(session)
                store.update { it.copy(courses = listOf(course), materials = listOf(material)) }
            }
            val vm = StudyModel(app).also { models.put("video", it) }
            ui.setContent { StudyFlowTheme { StudyFlowApp(vm) } }
            ui.waitUntil(10_000) { vm.loaded }
            ui.runOnIdle { vm.page = "我的课程" }
            ui.onNodeWithText(course.name).performClick()
            ui.onNodeWithText("联网视频").performClick()
            ui.onNode(hasText(course.name) and hasSetTextAction()).assertExists()
            ui.onNodeWithText("关闭").performClick()
            ui.onNodeWithText("知识点").performClick()
            ui.onNodeWithText("搜视频").performClick()
            ui.onNode(hasText("binary search") and hasSetTextAction()).assertExists()
            ui.onNodeWithText("搜索视频").performClick()
            ui.waitUntil(30_000) { ui.onAllNodesWithText("打开原站").fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithText("打开原站").onFirst().performScrollTo().performClick()
            assertEquals(1, original.hits)
            ui.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("应用内播放"))
            ui.onNodeWithText("应用内播放").performScrollTo().performClick()
            if (arguments.getString("assertPlayback") == "true") verifyPlayback()
            ui.onNodeWithText("关闭播放").assertIsDisplayed().performClick()
            ui.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("字幕与讲解"))
            ui.onNodeWithText("字幕与讲解").performScrollTo().performClick()
            ui.waitUntil(45_000) { ui.onAllNodesWithText("关键词匹配片段").fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodesWithText("0:00–", substring = true).onFirst().performClick()
            ui.onNodeWithText("打开原站时间点").performScrollTo().performClick()
            assertEquals(2, original.hits)
            ui.onNodeWithText("生成摘要与讲解").performScrollTo().performClick()
            ui.waitUntil(65_000) {
                runCatching {
                    ui.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText("AI 摘要"))
                    ui.onAllNodesWithText("字幕依据").fetchSemanticsNodes().isNotEmpty()
                }.getOrDefault(false)
            }
            ui.onNodeWithText("AI 讲解").assertExists()
        } finally {
            runner.removeMonitor(original)
            ui.runOnIdle { models.clear() }
            context.deleteSharedPreferences(prefs)
            directory.deleteRecursively()
            HttpsURLConnection.setDefaultSSLSocketFactory(oldTls)
        }
    }

    private fun verifyPlayback() {
        val browser = onView(isAssignableFrom(WebView::class.java))
        fun evaluate(script: String): String? {
            val reply = LinkedBlockingQueue<String>()
            browser.check { view, failure ->
                if (failure != null) throw failure
                (view as WebView).evaluateJavascript(script) { reply.offer(it ?: "null") }
            }
            return reply.poll(2, TimeUnit.SECONDS)
        }
        try {
            ui.waitUntil(30_000) { evaluate("document.querySelector('video')?.currentTime")?.toDoubleOrNull()?.let { it > 1 } == true }
        } catch (failure: ComposeTimeoutException) {
            val player = evaluate("""(() => {
                const v = document.querySelector('video');
                return { time:v?.currentTime, paused:v?.paused, ready:v?.readyState, network:v?.networkState, error:v?.error?.message,
                    started:document.querySelector('.video-js')?.classList.contains('vjs-has-started') };
            })()""")
            throw AssertionError("Playback did not advance. Player state: $player", failure)
        }
    }
}
