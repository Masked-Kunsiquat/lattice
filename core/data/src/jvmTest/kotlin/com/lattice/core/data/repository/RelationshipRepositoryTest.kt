package com.lattice.core.data.repository

import com.lattice.core.data.util.InputProblem
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RelationshipRepositoryTest {
    private lateinit var f: RepoFixture
    private val repo get() = f.relationships
    private var sam = 0L
    private var jo = 0L

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        sam = ok(f.people.create("Sam", "sam"))
        jo = ok(f.people.create("Jo", "jo"))
    }

    @AfterTest
    fun tearDown() = f.close()

    private fun assertInvalid(result: DataResult<*>, problem: InputProblem) {
        val error = assertIs<DataResult.Error>(result)
        assertEquals(problem, assertIs<AppError.ValidationError.Refused>(error.throwable).problem)
    }

    @Test
    fun linkShowsOnBothPagesWithEachSidesLabel() = runTest {
        ok(repo.link(sam, jo, otherIs = "mom", personIsToOther = "child"))
        val onSam = repo.relationships(sam).first().links.single()
        val onJo = repo.relationships(jo).first().links.single()
        assertEquals(PersonLinkView(onSam.linkId, jo, "Jo", "mom", personIs = "child"), onSam)
        assertEquals(PersonLinkView(onJo.linkId, sam, "Sam", "child", personIs = "mom"), onJo)
    }

    @Test
    fun linkNormalisesOrder() = runTest {
        val id = ok(repo.link(jo, sam, otherIs = "child", personIsToOther = "mom"))
        val row = f.db.relationshipDao().getLink(id)!!
        assertEquals(minOf(sam, jo), row.personA)
        assertEquals(maxOf(sam, jo), row.personB)
        val fromSam = repo.relationships(sam).first().links.single()
        assertEquals("mom", fromSam.otherIs)
        assertEquals("child", repo.relationships(jo).first().links.single().otherIs)
    }

    @Test
    fun selfLinkRejected() = runTest {
        assertInvalid(repo.link(sam, sam, "friend", "friend"), InputProblem.LINK_TO_SELF)
    }

    @Test
    fun blankConnectionRejected() = runTest {
        assertInvalid(repo.link(sam, jo, " ", "friend"), InputProblem.CONNECTION_BLANK)
        val id = ok(repo.link(sam, jo, "friend", "friend"))
        assertInvalid(repo.editLink(id, sam, "friend", ""), InputProblem.CONNECTION_BLANK)
    }

    @Test
    fun editByAnOutsiderRejected() = runTest {
        val lee = ok(f.people.create("Lee", "lee"))
        val id = ok(repo.link(sam, jo, "friend", "friend"))
        assertInvalid(repo.editLink(id, lee, "friend", "friend"), InputProblem.NOT_IN_LINK)
    }

    @Test
    fun blankLabelNameRejected() = runTest {
        assertInvalid(repo.addLabel("  "), InputProblem.LABEL_NAME_BLANK)
        val id = ok(repo.addLabel("neighbour"))
        assertInvalid(repo.renameLabel(id, ""), InputProblem.LABEL_NAME_BLANK)
    }

    @Test
    fun duplicatePairRejected() = runTest {
        ok(repo.link(sam, jo, "friend", "friend"))
        assertInvalid(repo.link(sam, jo, "partner", "partner"), InputProblem.ALREADY_LINKED)
        assertInvalid(repo.link(jo, sam, "partner", "partner"), InputProblem.ALREADY_LINKED)
    }

    @Test
    fun editLinkUsesViewerSide() = runTest {
        val id = ok(repo.link(sam, jo, "friend", "friend"))
        ok(repo.editLink(id, jo, otherIs = "child", viewerIsToOther = "mom"))
        assertEquals("child", repo.relationships(jo).first().links.single().otherIs)
        assertEquals("mom", repo.relationships(sam).first().links.single().otherIs)
        ok(repo.unlink(id))
        assertTrue(repo.relationships(sam).first().links.isEmpty())
    }

    @Test
    fun deletingPersonRemovesTheirLinks() = runTest {
        ok(repo.link(sam, jo, "friend", "friend"))
        ok(f.people.delete(jo))
        assertTrue(repo.relationships(sam).first().links.isEmpty())
    }

    @Test
    fun builtInLabelCannotBeDeleted() = runTest {
        val builtin = repo.labels().first().first { it.builtinKey != null }
        assertInvalid(repo.deleteLabel(builtin.id), InputProblem.LABEL_BUILTIN)
        assertTrue(repo.labels().first().any { it.id == builtin.id })
    }

    @Test
    fun deletingCustomLabelUnassigns() = runTest {
        val id = ok(repo.addLabel("Neighbour"))
        assertInvalid(repo.addLabel("neighbour"), InputProblem.LABEL_TAKEN)
        ok(repo.setPersonLabels(sam, setOf(id)))
        assertEquals(listOf(sam), f.people.people(id).first().map { it.id })
        ok(repo.deleteLabel(id))
        assertTrue(f.people.people().first().isNotEmpty())
        assertTrue(repo.labels().first().none { it.id == id })
        assertEquals(0, f.db.relationshipDao().countLabels(listOf(id)))
    }

    @Test
    fun renamingALabelToACaseVariantOfItselfIsAllowed() = runTest {
        val id = ok(repo.addLabel("Neighbour"))
        ok(repo.renameLabel(id, "NEIGHBOUR"))
        assertEquals("NEIGHBOUR", repo.labels().first().single { it.id == id }.name)
    }

    @Test
    fun aMissingLabelIdKeepsThePersonsLabels() = runTest {
        val family = repo.labels().first().first { it.builtinKey == "family" }
        ok(repo.setPersonLabels(sam, setOf(family.id)))
        val error = assertIs<DataResult.Error>(repo.setPersonLabels(sam, setOf(family.id, 999)))
        assertIs<AppError.DatabaseError.NotFound>(error.throwable)
        assertEquals(listOf("Family"), repo.relationships(sam).first().labels.map { it.name })
        assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(repo.setPersonLabels(999, emptySet())).throwable)
    }

    @Test
    fun peopleFilterByLabel() = runTest {
        val friend = repo.labels().first().first { it.builtinKey != null }
        ok(repo.setPersonLabels(jo, setOf(friend.id)))
        assertEquals(listOf("Jo"), f.people.people(friend.id).first().map { it.displayName })
        assertEquals(2, f.people.people().first().size)
        ok(repo.setPersonLabels(jo, emptySet()))
        assertTrue(f.people.people(friend.id).first().isEmpty())
    }

    @Test
    fun relationshipsLabelsAreOnlyThePersonsOwn() = runTest {
        val all = repo.labels().first()
        assertEquals(3, all.size)
        val family = all.first { it.builtinKey == "family" }
        val work = all.first { it.builtinKey == "work" }
        val neighbour = ok(repo.addLabel("Neighbour"))
        // Assigned out of order: the person's labels still come back in sort order.
        ok(repo.setPersonLabels(sam, setOf(neighbour, work.id, family.id)))
        assertEquals(listOf("Family", "Work", "Neighbour"), repo.relationships(sam).first().labels.map { it.name })
        assertTrue(repo.relationships(jo).first().labels.isEmpty())
        // labels() is still every label, for pickers.
        assertEquals(4, repo.labels().first().size)
    }
}
