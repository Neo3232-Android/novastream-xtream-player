package com.neo.novastream

import androidx.paging.PagingSource
import com.neo.novastream.data.CatalogRepository
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DownloadsRepository
import com.neo.novastream.data.MetadataRepository
import com.neo.novastream.data.OrderedCatalogPagingSource
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SyncRepository
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Audit E architecture gates (v1.2.227 subset): the module graph,
 * repository boundaries and CI checks that were tightened in
 * build files / workflow / Repositories.kt, locked in as tests so
 * they cannot silently regress. These read the repo's own build
 * files and workflow (Gradle unit tests run from the module dir
 * inside the checkout) -- if a future change legitimately needs a
 * new api() dependency or CI shape, update this test in the same
 * change and say why; do not just delete the assertion.
 */
class V227AuditETest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(8) {
            val current = dir ?: return@repeat
            if (File(current, "settings.gradle.kts").isFile &&
                File(current, "app/build.gradle.kts").isFile
            ) {
                return current
            }
            dir = current.parentFile
        }
        fail("repo root not found from ${System.getProperty("user.dir")}")
        error("unreachable")
    }

    private fun read(relative: String): String =
        File(repoRoot(), relative).readText()

    /** Trimmed `api(...)` dependency lines of a module build file. */
    private fun apiLines(relative: String): Set<String> =
        read(relative).lines()
            .map { it.trim() }
            .filter { it.startsWith("api(") }
            .toSet()

    @Test fun repositoryInterfacesDoNotLeakPersistenceOrTransport() {
        // Boundary contract: Room/DataStore/SQLite/OkHttp stay
        // inside :data behind Store/XtreamApi. PagingData is the
        // one deliberate exception (the grid consumes it).
        val forbidden = listOf(
            "androidx.room",
            "androidx.datastore",
            "androidx.sqlite",
            "okhttp3",
        )
        val interfaces = listOf(
            CatalogRepository::class.java,
            MetadataRepository::class.java,
            DownloadsRepository::class.java,
            SyncRepository::class.java,
        )
        for (iface in interfaces) {
            val signatures = iface.declaredMethods.flatMap { method ->
                listOf(method.genericReturnType.toString()) +
                    method.genericParameterTypes.map { it.toString() }
            }
            for (signature in signatures) {
                for (prefix in forbidden) {
                    assertFalse(
                        "${iface.simpleName} leaks $prefix via $signature",
                        signature.contains(prefix),
                    )
                }
            }
        }
    }

    @Test fun pagingSourceNegativeKeyIsLoadErrorNotCrash() = runBlocking {
        val ordered = listOf(
            StreamItem(id = "1", name = "Title 1", type = ContentType.VOD),
        )
        val source = OrderedCatalogPagingSource(ordered) { ids ->
            ids.map { ordered.first() }
        }
        val result = source.load(
            PagingSource.LoadParams.Append(
                key = -1, loadSize = 4, placeholdersEnabled = false,
            ),
        )
        assertTrue(result is PagingSource.LoadResult.Error)
    }

    @Test fun moduleApiSurfaceIsExactlyThePublicSignatures() {
        // :core re-exports serialization (model serializers) and
        // the Compose runtime carrying @Immutable on the public
        // models (:feature:sync compiles against them without
        // declaring Compose, so that one stays api deliberately).
        assertEquals(
            setOf(
                "api(libs.kotlinx.serialization.json)",
                "api(platform(libs.compose.bom))",
                "api(libs.compose.runtime)",
            ),
            apiLines("core/build.gradle.kts"),
        )
        // :data re-exports only what repository/model signatures
        // expose: :core models, Json, Flow/StateFlow, PagingData.
        // Room/DataStore/SQLite/OkHttp/Media3 are implementation.
        assertEquals(
            setOf(
                "api(project(\":core\"))",
                "api(libs.kotlinx.serialization.json)",
                "api(libs.kotlinx.coroutines.android)",
                "api(libs.androidx.paging.runtime)",
            ),
            apiLines("data/build.gradle.kts"),
        )
        // :ui re-exports only Compose types from composable
        // signatures; :data/Coil/icons/coroutines are internal.
        assertEquals(
            setOf(
                "api(platform(libs.compose.bom))",
                "api(libs.compose.ui)",
                "api(libs.compose.ui.graphics)",
                "api(libs.compose.material3)",
            ),
            apiLines("ui/build.gradle.kts"),
        )
        // Feature modules re-export nothing: :app declares every
        // dependency itself.
        for (feature in listOf("catalog", "detail", "player", "sync")) {
            assertEquals(
                "feature:$feature must not re-export dependencies",
                emptySet<String>(),
                apiLines("feature/$feature/build.gradle.kts"),
            )
        }
    }

    @Test fun dependencyDirectionStaysAcyclicAndLayered() {
        // :core depends on no project module.
        assertFalse(read("core/build.gradle.kts").contains("project("))
        // :data depends only on :core -- never UI/feature/app --
        // and never on the player artifact (it uses Media3
        // common/datasource/database caches only).
        val dataBuild = read("data/build.gradle.kts")
        assertFalse(dataBuild.contains("project(\":ui\")"))
        assertFalse(dataBuild.contains("project(\":app\")"))
        assertFalse(dataBuild.contains("project(\":feature"))
        assertFalse(dataBuild.contains("libs.media3.exoplayer"))
        // :app does not declare persistence libraries: Room/SQLite/
        // DataStore are :data implementation details.
        val appBuild = read("app/build.gradle.kts")
        assertFalse(appBuild.contains("libs.androidx.room3"))
        assertFalse(appBuild.contains("libs.androidx.sqlite"))
        assertFalse(appBuild.contains("libs.androidx.datastore"))
    }

    @Test fun lintGateConfiguredInEveryModule() {
        val modules = listOf(
            "app/build.gradle.kts",
            "core/build.gradle.kts",
            "data/build.gradle.kts",
            "ui/build.gradle.kts",
            "feature/catalog/build.gradle.kts",
            "feature/detail/build.gradle.kts",
            "feature/player/build.gradle.kts",
            "feature/sync/build.gradle.kts",
        )
        for (module in modules) {
            assertTrue(
                "$module must keep the lint gate",
                read(module).contains("abortOnError = true"),
            )
        }
    }

    @Test fun ciRunsReleaseTestsAllModuleLintArabicSmokeAndCoverage() {
        val workflow = read(".github/workflows/android.yml")
        // Release unit tests actually run, not just compile.
        assertTrue(workflow.contains(":app:testReleaseUnitTest"))
        assertTrue(workflow.contains(":ui:testReleaseUnitTest"))
        // Lint covers every module, both variants.
        for (module in listOf(
            ":app", ":core", ":data", ":ui",
            ":feature:catalog", ":feature:detail",
            ":feature:player", ":feature:sync",
        )) {
            assertTrue(
                "CI must lint $module debug",
                workflow.contains("$module:lintDebug"),
            )
            assertTrue(
                "CI must lint $module release",
                workflow.contains("$module:lintRelease"),
            )
        }
        // Arabic/RTL launch smoke and JaCoCo coverage report.
        assertTrue(workflow.contains("set-app-locales"))
        assertTrue(workflow.contains("--locales ar"))
        assertTrue(
            workflow.contains(":app:createDebugUnitTestCoverageReport"),
        )
        // Instrumented tests are not gated away from pull requests.
        val instrumented = workflow.substringAfter("\n  instrumented:")
        assertFalse(
            instrumented.contains("github.event_name != 'pull_request'"),
        )
        // Every action is SHA-pinned, never a floating tag.
        val floatingTag = Regex("""uses:\s*\S+@v\d""")
        assertFalse(
            "actions must be SHA-pinned: " +
                floatingTag.find(workflow)?.value,
            floatingTag.containsMatchIn(workflow),
        )
    }
}
