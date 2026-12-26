package com.lattice.core.sample

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.getOrThrow
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** What [seedSampleData] did. */
sealed interface SampleDataResult {
    data class Added(val entries: Int, val checkIns: Int, val people: Int, val photos: Int) : SampleDataResult

    /** The journal already holds entries or people: nothing was written. */
    data object Refused : SampleDataResult
}

/** Photos go only on entries in the last this many days, whatever the journal's length. */
const val PHOTO_DAYS = 56

/** One run at a time: a second one started meanwhile would find the journal still empty and fill it twice. */
private val oneRun = Mutex()

/**
 * Debug only: fills an empty journal with [days] days of made-up history ending at [now] (photos only in
 * the last [PHOTO_DAYS] days, so a long journal for Insights' speed stays quick to write), through
 * the same repositories the app uses (a [SeedClock] moved to each moment stands in for the real one).
 * [image] makes the bytes of the photo with that index; a photo the store refuses is left out.
 * Throws on any other failed save. Every name and text here is invented.
 *
 * Once it starts writing it runs to the end even if the caller is cancelled: a half-written seed
 * would leave people behind, and every later run would then refuse.
 */
suspend fun seedSampleData(
    db: LatticeDatabase,
    photoStore: PhotoStore,
    now: Instant,
    zone: TimeZone,
    image: (index: Int) -> ByteArray,
    seed: Long = 20261211L,
    days: Int = 56,
): SampleDataResult = oneRun.withLock {
    val clock = SeedClock(now, zone)
    val journal = JournalRepository(db, clock, photoStore)
    val people = PeopleRepository(db, journal, clock)
    if (journal.timeline().first().isNotEmpty() || people.people().first().isNotEmpty()) return@withLock SampleDataResult.Refused
    withContext(NonCancellable) {
        Seeder(db, photoStore, clock, journal, people, now, zone, image, Random(seed), days).run()
    }
}

private class Seeder(
    db: LatticeDatabase,
    private val photoStore: PhotoStore,
    private val clock: SeedClock,
    private val journal: JournalRepository,
    private val people: PeopleRepository,
    private val now: Instant,
    private val zone: TimeZone,
    private val image: (Int) -> ByteArray,
    private val random: Random,
    private val days: Int,
) {
    private val memory = PersonMemoryRepository(db, clock)
    private val relationships = RelationshipRepository(db)
    private val reminders = ReminderRepository(db, clock)
    private val trackers = TrackerRepository(db)
    private val today = now.toLocalDateTime(zone).date
    private val firstDay = today.minus(DatePeriod(days = days - 1))
    private val firstPhotoDay = today.minus(DatePeriod(days = PHOTO_DAYS - 1))

    private var entries = 0
    private var checkIns = 0
    private var photos = 0
    private var photoIndex = 0

    private data class Person(val id: Long, val name: String, val handle: String, val lift: Double)

    suspend fun run(): SampleDataResult.Added {
        clock.set(at(firstDay, 9, 0))
        val cast = addPeople()
        addMemory(cast)
        val tags = trackers.all().first().filter { !it.archived }.associateBy { it.tag }
        var day = firstDay
        while (day <= today) {
            addDay(day, cast, tags)
            day = day.plus(DatePeriod(days = 1))
        }
        return SampleDataResult.Added(entries, checkIns, cast.size, photos)
    }

    private suspend fun addPeople(): List<Person> = PEOPLE.map { (name, handle, lift) ->
        Person(people.create(name, handle).getOrThrow(), name, handle, lift)
    }

    private suspend fun addMemory(cast: List<Person>) {
        val all = relationships.labels().first()
        val labels = all.associateBy { it.builtinKey }
        // An empty journal can still hold labels the user made: reuse one with this name.
        val climbing = all.firstOrNull { it.name.trim().equals("Climbing", ignoreCase = true) }?.id
            ?: relationships.addLabel("Climbing").getOrThrow()
        val labelPlan = listOf(
            setOf(labels.getValue("family").id),
            setOf(labels.getValue("friend").id, climbing),
            setOf(labels.getValue("work").id),
            setOf(labels.getValue("friend").id),
            setOf(labels.getValue("family").id),
            setOf(labels.getValue("work").id, climbing),
            setOf(labels.getValue("friend").id),
            emptySet(),
        )
        cast.zip(labelPlan).forEach { (p, ids) -> relationships.setPersonLabels(p.id, ids).getOrThrow() }

        val categories = memory.categories().first().associateBy { it.builtinKey }
        val facts = listOf(
            "notes" to "Allergic to cats",
            "likes" to "Dark chocolate",
            "likes" to "Board games",
            "dislikes" to "Loud restaurants",
            "notes" to "Moving house in spring",
            "likes" to "Jazz records",
            "notes" to "Learning to play cello",
            "dislikes" to "Cilantro",
        )
        cast.zip(facts).forEach { (p, fact) ->
            memory.addDetail(p.id, categories.getValue(fact.first).id, fact.second).getOrThrow()
        }

        // A leap year, so a run four days before Feb 29 still makes a valid date.
        val soon = today.plus(DatePeriod(days = 4))
        memory.addDate(cast[0].id, "Birthday", soon.month.ordinal + 1, soon.day, 1960, repeatsYearly = true, headsUpDays = 7).getOrThrow()
        memory.addDate(cast[1].id, "Birthday", 3, 14, null, repeatsYearly = true, headsUpDays = 3).getOrThrow()
        memory.addDate(cast[3].id, "Wedding anniversary", 9, 2, 2019, repeatsYearly = true, headsUpDays = null).getOrThrow()

        memory.addGift(cast[0].id, "Gardening gloves", "Birthday").getOrThrow()
        val bought = memory.addGift(cast[0].id, "Pottery class voucher", "Birthday").getOrThrow()
        val given = memory.addGift(cast[1].id, "Climbing chalk bag", null).getOrThrow()
        memory.setGiftStatus(bought, GiftStatus.BOUGHT).getOrThrow()
        memory.setGiftStatus(given, GiftStatus.GIVEN).getOrThrow()

        relationships.link(cast[0].id, cast[4].id, "sister", "sister").getOrThrow()
        relationships.link(cast[1].id, cast[5].id, "partner", "partner").getOrThrow()

        reminders.setStayInTouch(cast[4].id, 2).getOrThrow()
        reminders.setStayInTouch(cast[7].id, 3).getOrThrow()
    }

    private suspend fun addDay(day: LocalDate, cast: List<Person>, tags: Map<String, TrackerEntity>) {
        val sleep = (7.0 + gaussian() * 1.1).coerceIn(4.0, 10.0).roundTo(0.5)
        val exercise = random.nextDouble() < 0.4
        val walk = random.nextDouble() < 0.5
        val outside = walk || random.nextDouble() < 0.3
        val coffee = random.nextInt(0, 4)
        val alcohol = if (day.dayOfWeek.ordinal >= 4 && random.nextDouble() < 0.4) random.nextInt(1, 3) else 0
        val weekday = day.dayOfWeek.ordinal < 5
        // Never Gus, the last: one person nobody has met has a page with no days on it and a reminder that is always due.
        val company = if (random.nextDouble() < 0.35) cast[random.nextInt(cast.size - 1)] else null

        val baseValence = 0.18 * (sleep - 7.0) + (if (outside) 0.1 else 0.0) + (company?.lift ?: 0.0)
        val baseEnergy = (if (exercise) 0.35 else -0.1) + 0.1 * (sleep - 7.0) - 0.05 * coffee.coerceAtMost(1)

        val slots = buildList {
            add(at(day, 8, random.nextInt(0, 50)) to Slot.MORNING)
            if (random.nextDouble() < 0.55) add(at(day, 13, random.nextInt(0, 50)) to Slot.MIDDAY)
            if (random.nextDouble() < 0.75) add(at(day, 20, random.nextInt(0, 50)) to Slot.EVENING)
        }
        val writes = mutableListOf<Pair<Instant, suspend (Instant) -> Unit>>()
        for ((time, slot) in slots) {
            val mood = Mood.fromGrid(baseValence + gaussian() * 0.35, baseEnergy + gaussian() * 0.35)
            val taps = buildList {
                fun tap(tag: String, value: Double?) = tags[tag]?.let { add(TrackerTap(it.id, if (it.kind == TrackerKind.TOGGLE) null else value)) }
                when (slot) {
                    Slot.MORNING -> {
                        tap("sleep", sleep)
                        if (coffee > 0) tap("coffee", coffee.toDouble())
                        if (random.nextDouble() < 0.9) tap("meds", null)
                    }

                    Slot.MIDDAY -> {
                        if (weekday) tap("work", null)
                        if (walk) tap("walk", null)
                        if (outside) tap("outside", null)
                    }

                    Slot.EVENING -> {
                        if (exercise) tap("exercise", null)
                        if (alcohol > 0) tap("alcohol", alcohol.toDouble())
                        if (random.nextDouble() < 0.4) tap("cooking", null)
                        if (random.nextDouble() < 0.3) tap("reading", null)
                        if (random.nextDouble() < 0.2) tap("gaming", null)
                        if (random.nextDouble() < 0.15) tap("cleaning", null)
                    }
                }
            }
            val with = if (slot == Slot.EVENING && company != null) {
                listOf(WithPerson(company.id, ContactMode.entries[random.nextInt(ContactMode.entries.size)]))
            } else {
                emptyList()
            }
            val note = if (random.nextDouble() < 0.3) CHECK_IN_NOTES.getValue(slot).let { it[random.nextInt(it.size)] } else ""
            writes += time to { t ->
                clock.set(t)
                journal.saveEntry(null, EntryDraft(note, mood, taps = taps, with = with)).getOrThrow()
                checkIns++
            }
        }
        if (random.nextDouble() < 0.5) {
            val time = at(day, 21, random.nextInt(10, 55))
            val text = entryText(cast, company)
            val mood = if (random.nextDouble() < 0.6) Mood.fromGrid(baseValence + gaussian() * 0.3, null) else null
            // Drawn on every day, so the same seed gives the same journal whatever the length.
            val drawn = if (random.nextDouble() < 0.5) random.nextInt(1, 4) else 0
            val photoCount = if (day >= firstPhotoDay) drawn else 0
            val indexes = List(photoCount) { photoIndex++ }
            writes += time to { t ->
                clock.set(t)
                val refs = indexes.mapNotNull { addPhoto(it) }
                journal.saveEntry(null, EntryDraft(text, mood, t, refs)).getOrThrow()
                entries++
            }
        }
        val due = writes.filter { it.first <= now }
        if (day == today && due.isEmpty() && writes.isNotEmpty()) {
            writes.first().second(now)
        } else {
            due.forEach { (t, write) -> write(t) }
        }
    }

    private suspend fun addPhoto(index: Int): PhotoRef? = when (val r = photoStore.add(image(index))) {
        is DataResult.Success -> {
            photos++
            PhotoRef(r.data.fileName, r.data.width, r.data.height)
        }

        else -> null
    }

    private fun entryText(cast: List<Person>, company: Person?): String {
        val other = company ?: cast[random.nextInt(cast.size)]
        val template = ENTRY_TEMPLATES[random.nextInt(ENTRY_TEMPLATES.size)]
        return template.replace("{p}", "@${other.handle}")
    }

    /** [hour]:[minute] after the start of [day]; on a DST change day the wall clock is an hour off, never the date. */
    private fun at(day: LocalDate, hour: Int, minute: Int): Instant = day.atStartOfDayIn(zone) + (hour * 60 + minute).minutes

    /** A standard normal draw (Box-Muller). */
    private fun gaussian(): Double {
        val u = random.nextDouble().coerceAtLeast(1e-9)
        val v = random.nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2.0 * kotlin.math.PI * v)
    }

    private fun Double.roundTo(step: Double): Double = kotlin.math.round(this / step) * step

    private enum class Slot { MORNING, MIDDAY, EVENING }

    private companion object {
        /** Invented people: (display name, handle, how much an evening with them lifts mood). */
        val PEOPLE = listOf(
            Triple("Mira Calder", "mira", 0.25),
            Triple("Tobias Wren", "tobias", 0.2),
            Triple("Priya Anand", "priya", -0.05),
            Triple("Jonah Okafor", "jonah", 0.1),
            Triple("Elsie Calder", "elsie", 0.15),
            Triple("Rafael Ponce", "rafa", 0.05),
            Triple("Noor Haddad", "noor", 0.2),
            Triple("Gus Lindqvist", "gus", 0.0),
        )

        val CHECK_IN_NOTES = mapOf(
            Slot.MORNING to listOf("Slow start", "Good focus this morning", "Felt rested", "Groggy"),
            Slot.MIDDAY to listOf("Tired after lunch", "Busy day", "Headache in the afternoon", "Nice weather"),
            Slot.EVENING to listOf("Quiet evening", "Long day", "Winding down", "Good dinner"),
        )

        val ENTRY_TEMPLATES = listOf(
            "Long walk with {p} along the river ~riverside. Talked about +travel plans.",
            "Dinner at ~home with {p}. Tried a new curry recipe #cooking",
            "Coffee with {p} at ~cafe_luna before work. +work has been hectic.",
            "Called {p} tonight. Good to catch up. #reading",
            "Climbing session at ~the_wall. {p} sent the blue route! +climbing",
            "Rainy Sunday. Finished a book and cleaned the kitchen #cleaning. Messaged {p}.",
            "Team lunch ~office. {p} presented the roadmap. +work",
            "Farmers market ~market_square with {p}. Bought too many tomatoes.",
            "Couldn't sleep well, read for a bit. Thinking about what {p} said. +health",
            "Board game night at ~home: {p} won twice. +friends",
        )
    }
}
