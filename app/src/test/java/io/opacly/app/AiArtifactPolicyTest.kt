package io.opacly.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiArtifactPolicyTest {
    @Test fun secretsPluginAllowsOnlyThePublicBackendSetting() {
        val excluded = Regex(requireNotNull(System.getProperty("opacly.excludedKeys")))
        assertFalse(excluded.containsMatchIn("BACKEND_BASE_URL"))
        for (name in listOf("GEMINI_API_KEY", "GOOGLE_API_KEY", "BACKEND_BASE_URL_KEY", "OTHER_TOKEN")) {
            assertTrue(excluded.matches(name))
        }
    }

    @Test fun generatedReleaseAndCurrentBuildConfigsExcludeProviderCredentials() {
        val releaseSource = requireNotNull(System.getProperty("opacly.releaseConfig"))
            .split(File.pathSeparator)
            .asSequence()
            .flatMap { File(it).walkTopDown() }
            .single { it.isFile && it.name == "BuildConfig.java" }
        // Only inspect declaration names. Field values must never appear in failure reports.
        val releaseFields = releaseSource.useLines { lines ->
            lines.filter { '=' in it }.map { it.substringBefore('=').trim().substringAfterLast(' ') }.toSet()
        }
        val currentFields = BuildConfig::class.java.declaredFields.map { it.name }.toSet()
        for (fields in listOf(releaseFields, currentFields)) {
            assertTrue("Backend configuration is missing", "BACKEND_BASE_URL" in fields)
            assertFalse("Provider key in BuildConfig", fields.any { it.endsWith("API_KEY", ignoreCase = true) })
        }
    }

    @Test fun clientDoesNotContainDirectProviderCallsOrExampleCredentials() {
        val module = File(requireNotNull(System.getProperty("opacly.moduleDir")))
        val service = module.resolve("src/main/java/io/opacly/app/data/GeminiService.kt").readText()
        val example = module.parentFile.resolve(".env.example").readText()
        for (marker in listOf("GEMINI_API_KEY", "generativelanguage.googleapis.com", "x-goog-api-key")) {
            assertFalse(service.contains(marker, ignoreCase = true))
            assertFalse(example.contains(marker, ignoreCase = true))
        }
    }
}
