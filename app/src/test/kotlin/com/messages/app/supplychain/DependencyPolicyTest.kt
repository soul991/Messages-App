package com.messages.app.supplychain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Offline checks for local scan inputs and advisory policy.
 * Live findings, expiry review and automation are separate release checks.
 */
class DependencyPolicyTest {

    private val repoRoot = File("..")

    private val scanner = File(repoRoot, "scripts/scan-dependencies.py")
    private val sbom = File(repoRoot, "scripts/generate-sbom.py")
    private val baselineFile = File(repoRoot, "gradle/accepted-advisories.json")
    private val appBuildFile = File("build.gradle.kts")

    @Test
    fun `the local scan inputs and scripts are present`() {
        // Each assertion below is vacuous against a missing file.
        for (file in listOf(scanner, sbom, baselineFile, appBuildFile)) {
            assertTrue("expected ${file.canonicalPath}", file.isFile)
        }
    }

    @Test
    fun `the build can still say what ships`() {
        // Everything downstream depends on the shipped-vs-build-time split, and
        // that split comes from one Gradle task reading releaseRuntimeClasspath.
        val text = appBuildFile.readText()
        assertTrue(
            "the shippedDependencies task is gone; scan-dependencies.py has no input without it",
            text.contains("""tasks.register("shippedDependencies")"""),
        )
        assertTrue(
            "shippedDependencies must resolve releaseRuntimeClasspath — any other " +
                "configuration includes code that never reaches the APK",
            text.contains("releaseRuntimeClasspath"),
        )
    }

    @Test
    fun `every accepted advisory is a complete, reviewable record`() {
        for ((index, entry) in acceptedEntries().withIndex()) {
            val where = "accepted-advisories.json entry $index"
            for (key in listOf("ids", "coordinate", "scope", "reason", "expires")) {
                assertTrue("$where is missing \"$key\"", entry.containsKey(key))
            }

            val ids = entry.getValue("ids").jsonArray
            assertTrue("$where accepts nothing; delete it instead", ids.isNotEmpty())

            // A reason is the whole justification for muting a finding. One that
            // says "false positive" and stops is not a record of anything.
            val reason = entry.getValue("reason").jsonPrimitive.content
            assertTrue(
                "$where has a reason too short to be an argument: \"$reason\"",
                reason.length >= 80,
            )

            val expires = entry.getValue("expires").jsonPrimitive.content
            assertTrue(
                "$where has an expiry that is not an ISO date: \"$expires\"",
                runCatching { java.time.LocalDate.parse(expires) }.isSuccess,
            )
        }
    }

    @Test
    fun `no accepted advisory is a wildcard`() {
        // The coordinate may be a glob — one entry can cover every artifact in a
        // group. The advisory ids may not: a wildcard there would suppress
        // future advisories in the same artifact, which is precisely the event
        // this scan exists to catch.
        for ((index, entry) in acceptedEntries().withIndex()) {
            for (id in entry.getValue("ids").jsonArray.map { it.jsonPrimitive.content }) {
                assertFalse(
                    "accepted-advisories.json entry $index uses a pattern advisory id " +
                        "(\"$id\"); ids must be exact",
                    id.isBlank() || id.contains('*') || id.contains('?'),
                )
            }
        }
    }

    @Test
    fun `exceptions apply only to build dependencies`() {
        // Build-time findings are a judgement call about a machine we control.
        // A shipped finding is code on a user's phone reachable from a received
        // message, and no expiry date makes that acceptable by default.
        val scopes = acceptedEntries().map { it.getValue("scope").jsonPrimitive.content }
        assertEquals(
            "Any exception for shipped code requires a separate review",
            emptyList<String>(), scopes.filterNot { it == "build" },
        )
    }

    private fun acceptedEntries(): List<JsonObject> {
        val root = Json.parseToJsonElement(baselineFile.readText()).jsonObject
        val accepted = root["accepted"] as? JsonArray
            ?: error("accepted-advisories.json has no \"accepted\" array")
        return accepted.map { it.jsonObject }
    }
}
