package com.lattice.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The rules in CLAUDE.md that a program can check (#151), over every module's shipped and debug code.
 * CLAUDE.md says why each one exists; this only stops it being broken by accident. A rule that needs
 * an exception names it here, with the reason.
 */
class HouseRulesTest {
    private val files: List<KoFileDeclaration> = Konsist.scopeFromProduction().files.toList()

    private val KoFileDeclaration.place: String get() = projectPath.replace('\\', '/').trimStart('/')

    /** Fails naming each place, so the message says what to fix. */
    private fun assertNone(rule: String, broken: List<String>) = assertTrue(broken.isEmpty(), "$rule\n" + broken.joinToString("\n") { "  $it" })

    /** `file:line: text` for each line of these files that [pattern] matches. */
    private fun List<KoFileDeclaration>.linesWith(pattern: Regex): List<String> = flatMap { file ->
        file.text.lines().withIndex().filter { pattern.containsMatchIn(it.value) }.map { "${file.place}:${it.index + 1}: ${it.value.trim()}" }
    }

    /** Without this, a rule over files that were never found would pass. */
    @Test fun everyModuleIsRead() {
        val modules = listOf("app", "shared") + listOf("ai", "data", "sample", "ui").map { "core/$it" } +
            listOf("insights", "journal", "people", "settings").map { "features/$it" }
        assertEquals(emptyList(), modules.filter { m -> files.none { it.place.startsWith("$m/src/") } })
    }

    @Test fun onlyAppClockReadsTheSystemClock() {
        val reads = Regex(
            """Clock\.System|currentSystemDefault\(\)|System\.currentTimeMillis\(\)|Instant\.now\(\)|LocalDate(Time)?\.now\(\)|""" +
                """java\.util\.Date\(|Calendar\.getInstance|SystemClock\.""",
        )
        assertNone("Read now and today through AppClock:", files.filter { it.name != "AppClock" }.linesWith(reads))
    }

    /** Repositories the app's screens and workers call. BackupRepository serves only the backup code, which works with exceptions. */
    private val repositories = files.filter { it.place.startsWith("core/data/src/") }
        .flatMap { it.classes() }
        .filter { it.name.endsWith("Repository") && it.name != "BackupRepository" }

    @Test fun repositoriesAnswerWithAResultOrAPlainFlow() {
        assertTrue(repositories.size >= 8, "found only ${repositories.map { it.name }}")
        val broken = repositories.flatMap { repository ->
            repository.functions(includeNested = false, includeLocal = false)
                .filter { !it.hasPrivateModifier && !it.hasInternalModifier }
                .filter { function ->
                    val type = function.returnType?.text.orEmpty()
                    if (function.hasSuspendModifier) !type.startsWith("DataResult<") else type.startsWith("Flow<DataResult<")
                }
                .map { "${repository.name}.${it.name}: ${it.returnType?.text ?: "no type"}" }
        }
        assertNone("A one-shot call returns a DataResult, an observed read a plain Flow:", broken)
    }

    /** With it, the compiler fails a caller that ignores the DataResult (`-Xreturn-value-checker`, root build file). */
    @Test fun ignoringARepositoryResultIsACompileError() = assertNone(
        "Mark the class @MustUseReturnValues:",
        repositories.filterNot { it.hasAnnotationWithName("MustUseReturnValues") }.map { it.name },
    )

    /**
     * What each module may import; anything not listed fails. Features never use each other: `shared`
     * joins them. `app` and `shared` sit on top and may use all, so they are not here.
     */
    private val mayUse = mapOf(
        "core.data" to emptySet(),
        "core.ai" to emptySet(),
        "core.sample" to setOf("core.data"),
        "core.ui" to setOf("core.data"),
        "features.insights" to setOf("core.data", "core.ui"),
        "features.journal" to setOf("core.data", "core.ui", "core.ai"),
        "features.people" to setOf("core.data", "core.ui"),
        "features.settings" to setOf("core.data", "core.ui", "core.ai"),
    )

    // Not Konsist's own assertArchitecture: in 0.18.1 `dependsOn` lets an undeclared dependency through.
    @Test fun modulesOnlyUseWhatTheyMay() {
        val module = Regex("""^com\.lattice\.((?:core|features)\.[a-z]+)""")
        val broken = files.flatMap { file ->
            val here = module.find(file.packagee?.name.orEmpty())?.groupValues?.get(1) ?: return@flatMap emptyList()
            val allowed = mayUse[here] ?: return@flatMap listOf("${file.place}: say in mayUse what $here may use")
            file.imports.map { it.name }.filter { name ->
                val used = module.find(name)?.groupValues?.get(1)
                used != null && used != here && used !in allowed
            }.map { "${file.place} imports $it" }
        }
        assertNone("A module uses one it may not:", broken)
    }

    @Test fun onlyTheDataLayerTouchesTheDatabase() = assertNone(
        "Go through a repository:",
        files.filterNot { it.place.startsWith("core/data/") }.linesWith(Regex("""^import com\.lattice\.core\.data\.db\.dao\.""")),
    )

    @Test fun nothingReachesTheNetwork() = assertNone(
        "Lattice is local only:",
        files.linesWith(Regex("""^import (java\.net|javax\.net|okhttp3|io\.ktor|retrofit2|android\.webkit|android\.net\.http)\.""")),
    )

    /** An exception's message can quote what was typed (a search the database refused does), so only its kind is logged. */
    @Test fun codeThatHoldsTheJournalNeverLogsAnException() {
        val logsTheException = Regex("""\blog\.[a-z]+\([^)]|\bLog\.[a-z]+\([^)]*, *(e|it|t|throwable)\)|\b[Ll]og\.[a-z]+.*\.(message|text)\b""")
        assertNone(
            "Log `e::class.simpleName`, never the exception or its message:",
            files.filter { it.place.startsWith("features/") || it.place.startsWith("core/") }.linesWith(logsTheException),
        )
    }

    /** Tables a backup leaves out on purpose. */
    private val notBackedUp = setOf(
        "SnoozeEntity", // refers to ids and expires anyway
        "EntryFtsEntity", // the search index, rebuilt from the entries
    )

    /**
     * A table or column added to the journal and forgotten in its backup would be lost on the next
     * restore, without a word. So each table has a backup row with the same fields, in a list of the document.
     */
    @Test fun everyTableAndColumnIsInTheBackup() {
        val fields = { type: KoClassDeclaration -> type.primaryConstructor?.parameters.orEmpty().map { "${it.name}: ${it.type.text}" } }
        val backup = files.single { it.name == "BackupDocument" }
        val rows = backup.classes().associateBy { it.name }
        val listed = fields(rows.getValue("BackupDocument")).map { it.substringAfter(": ") }
        val rowOf = backup.functions().filter { it.name == "toRow" }
            .associate { it.receiverType?.text.orEmpty() to it.text.substringAfter("= ").substringBefore("(") }
        val tables = files.flatMap { it.classes() }.filter { it.hasAnnotationWithName("Entity") }
        assertTrue(tables.size >= 20, "found only ${tables.map { it.name }}")

        assertNone(
            "Back it up (and mind BACKUP_FORMAT_VERSION), or name it in notBackedUp with the reason:",
            tables.filter { it.name !in notBackedUp }.mapNotNull { table ->
                val row = rows[rowOf[table.name]]
                when {
                    row == null -> "${table.name} has no backup row"

                    "List<${row.name}>" !in listed -> "${row.name} is not in BackupDocument"

                    fields(
                        table,
                    ) != fields(row) -> "${table.name} and ${row.name} differ: ${(fields(table) - fields(row).toSet()) + (fields(row) - fields(table).toSet())}"

                    else -> null
                }
            },
        )
    }

    /** A mention is never contact: a contact row is made from a check-in's explicit "with", or restored from a backup. */
    @Test fun onlyACheckInOrABackupWritesContact() = assertEquals(
        listOf("BackupDocument", "JournalRepository"),
        files.filter { file -> file.name != "PeopleEntities" && "EntryContactEntity(" in file.text }.map { it.name }.sorted(),
    )
}
