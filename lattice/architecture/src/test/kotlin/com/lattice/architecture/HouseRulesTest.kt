package com.lattice.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The rules in CLAUDE.md that a program can check (#151), over every module's shipped and debug code.
 * CLAUDE.md says why each one exists; this only stops it being broken by accident. A rule that needs
 * an exception names it here, with the reason. hangr, in `hangr/`, is another app with rules of its own (#234).
 */
class HouseRulesTest {
    private val files: List<KoFileDeclaration> = Konsist.scopeFromProduction().files.filterNot { it.place.startsWith("hangr/") }

    private val KoFileDeclaration.place: String get() = projectPath.replace('\\', '/').trimStart('/')

    /** Fails naming each place, so the message says what to fix. */
    private fun assertNone(rule: String, broken: List<String>) = assertTrue(broken.isEmpty(), "$rule\n" + broken.joinToString("\n") { "  $it" })

    /** `file:line: text` for each line of these files that [pattern] matches. */
    private fun List<KoFileDeclaration>.linesWith(pattern: Regex): List<String> = flatMap { file ->
        file.text.lines().withIndex().filter { pattern.containsMatchIn(it.value) }.map { "${file.place}:${it.index + 1}: ${it.value.trim()}" }
    }

    /** Without this, a rule over files that were never found would pass. */
    @Test fun everyModuleIsRead() {
        val modules = listOf("lattice/app", "lattice/shared") + listOf("ai", "data", "sample", "ui").map { "lattice/core/$it" } +
            listOf("insights", "journal", "people", "settings").map { "lattice/features/$it" } +
            listOf("backup", "base", "meaning", "nano/core", "nano/lab", "nano/mlkit", "ui").map { "shared/$it" }
        assertEquals(emptyList(), modules.filter { m -> files.none { it.place.startsWith("$m/src/") } })
    }

    @Test fun onlyAppClockReadsTheSystemClock() {
        val reads = Regex(
            """Clock\.[Ss]ystem|currentSystemDefault\(|currentTimeZone\(|currentTimeMillis\b|""" +
                """\b(Instant|LocalDate|LocalTime|LocalDateTime|ZonedDateTime|OffsetDateTime|Year|YearMonth|MonthDay)\.now\(|""" +
                """ZoneId\.systemDefault|TimeZone\.getDefault|java\.util\.Date\b|Calendar\.getInstance|GregorianCalendar\(|SystemClock\.|""" +
                """NSDate\(\)|NSDate\.(now|date)\b|NSTimeZone\.""",
        )
        assertNone(
            "Read now and today through AppClock:",
            files.filterNot {
                it.place == "shared/base/src/commonMain/kotlin/shared/base/time/AppClock.kt"
            }.linesWith(reads),
        )
    }

    /** Repositories the app's screens and workers call. BackupRepository serves only the backup code, which works with exceptions. */
    private val repositories = files.filter { it.place.startsWith("lattice/core/data/src/") }
        .flatMap { it.classes() }
        .filter { it.name.endsWith("Repository") && it.name != "BackupRepository" }

    @Test fun repositoriesAnswerWithAResultOrAPlainFlow() {
        assertTrue(repositories.size >= 8, "found only ${repositories.map { it.name }}")
        val broken = repositories.flatMap { repository ->
            repository.functions(includeNested = false, includeLocal = false)
                .filter { !it.hasPrivateModifier && !it.hasInternalModifier }
                .filter { function ->
                    val type = function.returnType?.text.orEmpty()
                    val plainFlow = type.startsWith("Flow<") && !type.startsWith("Flow<DataResult<")
                    !type.startsWith("DataResult<") && (function.hasSuspendModifier || !plainFlow)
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

    @Test fun theAiContractsUseNoAndroidAndNoCompose() = assertNone(
        "core/ai, shared/base, shared/backup and nano/core stay plain Kotlin; the ML Kit code is in nano/mlkit and app:",
        files.filter { file -> listOf("lattice/core/ai/", "shared/nano/core/", "shared/base/", "shared/backup/").any { file.place.startsWith(it) } }
            .linesWith(Regex("""^import (android|androidx|org\.jetbrains\.compose|com\.google)\.""")),
    )

    /** `shared/` is in Hangr too, so it can know neither app. */
    @Test fun theSharedCodeKnowsNoApp() {
        val shared = files.filter { it.place.startsWith("shared/") }
        assertNone("shared/ is in both apps:", shared.linesWith(Regex("""\bcom\.(lattice|closet)\.""")))
        assertNone(
            "Only app brings in Google's library, through nano/mlkit (and nano/lab in debug builds):",
            files.filterNot { it.place.startsWith("lattice/app/") || it.place.startsWith("shared/nano/mlkit/") || it.place.startsWith("shared/nano/lab/") }
                .linesWith(Regex("""^import (shared\.nano\.(mlkit|lab)|com\.google\.mlkit)\.""")),
        )
    }

    private val opensTheDatabase = setOf(
        "MainActivity", // opens it at start, before any screen, and closes it for an import's restart
        "DebugModules", // debug builds: the same restart after filling in the sample journal
        "SampleData", // debug builds: refuses to fill a journal that isn't empty
    )

    @Test fun onlyTheDataLayerTouchesTheDatabase() = assertNone(
        "Go through a repository:",
        files.filterNot { it.place.startsWith("lattice/core/data/") || it.name in opensTheDatabase }
            .linesWith(Regex("""^import com\.lattice\.core\.data\.db\.(dao\.|LatticeDatabase|getDatabase)""")),
    )

    @Test fun nothingReachesTheNetwork() = assertNone(
        "Lattice is local only:",
        files.linesWith(Regex("""^import (java\.net|javax\.net|okhttp3|io\.ktor|retrofit2|android\.webkit|android\.net\.http)\.""")),
    )

    /** A log call given the exception itself (as an argument or inside the text), or its message. `e::class.simpleName` is fine. */
    private val logsTheException = Regex(
        """\blog\.[a-z]+\([^)]|\bLog\.[a-z]+\([^)]*, *(e|it|t|throwable)\)|""" +
            """\b[Ll]og\.[a-z]+.*(\.(message|text)\b|\$(e|it|t|throwable)\b(?!::)|\$\{([a-zA-Z.]+\.)?(e|it|t|throwable)})""",
    )

    /** An exception's message can quote what was typed (a search the database refused does), so only its kind is logged. */
    @Test fun codeThatHoldsTheJournalNeverLogsAnException() = assertNone(
        "Log `e::class.simpleName`, never the exception or its message:",
        files.filter { file -> listOf("lattice/features/", "lattice/core/", "shared/").any { file.place.startsWith(it) } }.linesWith(logsTheException),
    )

    @Test fun theLogRuleKnowsEveryWayToLogAnException() {
        // "§" stands for the dollar sign, which a raw string would take as its own.
        val refused = listOf(
            """log.e(e) { "failed" }""",
            """Log.w(TAG, "failed", e)""",
            """log.w { "failed: §e" }""",
            """log.w { "failed: §{e.message}" }""",
            """log.w { "failed: §{found.throwable}" }""",
        ).map { it.replace('§', '$') }
        val fine = listOf(
            """log.w { "failed: §{e::class.simpleName}" }""",
            """log.w { "failed: §{found.throwable::class.simpleName}" }""",
            """log.d { "3 entries" }""",
        ).map { it.replace('§', '$') }
        assertEquals(emptyList(), refused.filterNot { logsTheException.containsMatchIn(it) })
        assertEquals(emptyList(), fine.filter { logsTheException.containsMatchIn(it) })
    }

    /** Tables a backup leaves out on purpose. */
    private val notBackedUp = setOf(
        "SnoozeEntity", // refers to ids and expires anyway
        "EntryFtsEntity", // the search index, rebuilt from the entries
        "EntryMeaningEntity", // what the entries mean, read from them again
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

    /** Strings, the guide, the README and the changelog (the owner's rule). Not code: a comment is nobody's screen. */
    @Test fun everythingToReadIsAmerican() {
        val root = File(Konsist.projectRootPath)
        val skipped = setOf("build", ".git", ".gradle", "work", "superpowers")
        val pages = setOf("README.md", "lattice/README.md", "lattice/CHANGELOG.md")
        val words = root.walkTopDown().onEnter { it.name !in skipped && it != root.resolve("hangr") }.filter { file ->
            val place = file.relativeTo(root).invariantSeparatorsPath
            file.name == "strings.xml" || place in pages || (place.startsWith("docs/site/") && file.extension == "md")
        }.toList()
        assertTrue(words.size >= 15, "found only ${words.map { it.name }}")
        val british = Regex(
            """licence|colour|favourite|behaviour|neighbour|honour|judgement|catalogue|dialogue|\bcentre|\bgrey|cancelled|travelling|""" +
                """(organ|recogn|summar|custom|personal|synchron|optim|minim|maxim|normal|initial|apolog|emphas|real)is(e|es|ed|ing|ation)\b|analyse|whilst|learnt""",
            RegexOption.IGNORE_CASE,
        )
        assertNone(
            "Write it the American way:",
            words.flatMap { file ->
                // Code in backticks and a string's own name keep the names the code has.
                file.readLines().map { it.replace(Regex("`[^`]*`|name=\"[^\"]*\""), "") }.withIndex()
                    .filter { british.containsMatchIn(it.value) }
                    .map { "${file.relativeTo(root).invariantSeparatorsPath}:${it.index + 1}: ${it.value.trim()}" }
            },
        )
    }
}
