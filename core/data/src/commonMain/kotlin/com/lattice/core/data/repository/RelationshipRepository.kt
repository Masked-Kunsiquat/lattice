package com.lattice.core.data.repository

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.entities.PersonLabelEntity
import com.lattice.core.data.db.entities.PersonLinkEntity
import com.lattice.core.data.db.entities.RelationshipLabelEntity
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.model.Relationships
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** Suggested (other is, person is) pairs when linking two people. */
val LINK_SUGGESTIONS = listOf(
    "mom" to "child",
    "dad" to "child",
    "partner" to "partner",
    "sibling" to "sibling",
    "friend" to "friend",
    "child" to "parent",
)

/**
 * How people are known (labels on a person) and how they relate (links between two people). A
 * link is stored once with `person_a < person_b`; each side keeps its own label.
 */
@MustUseReturnValues
class RelationshipRepository(private val db: LatticeDatabase) {
    private val dao = db.relationshipDao()

    /** Every label in order, for pickers. */
    fun labels(): Flow<List<RelationshipLabel>> = dao.labels().map { rows -> rows.map { it.toModel() } }

    /** The labels the person holds (in label order) and their links (by the other person's name). */
    fun relationships(personId: Long): Flow<Relationships> =
        combine(dao.personLabels(personId), dao.links(personId)) { labels, links ->
            Relationships(
                labels = labels.map { it.toModel() },
                links = links.map { PersonLinkView(it.linkId, it.otherId, it.otherName, it.otherIs, it.personIs) },
            )
        }

    // --- Labels ---

    suspend fun addLabel(name: String): DataResult<Long> = dataCall {
        val n = required(name, InputProblem.LABEL_NAME_BLANK)
        db.writeTransaction {
            requireNameFree(n, exceptId = null)
            dao.insertLabel(RelationshipLabelEntity(name = n, sortOrder = (dao.maxLabelSort() ?: -1) + 1))
        }
    }

    suspend fun renameLabel(id: Long, name: String): DataResult<Unit> = dataCall {
        val n = required(name, InputProblem.LABEL_NAME_BLANK)
        db.writeTransaction {
            val label = dao.getLabel(id) ?: throw AppError.DatabaseError.NotFound()
            requireNameFree(n, exceptId = id)
            dao.updateLabel(label.copy(name = n))
        }
    }

    /** Built-in labels cannot be deleted. A custom one is removed from everyone who held it. */
    suspend fun deleteLabel(id: Long): DataResult<Unit> = dataCall {
        db.writeTransaction {
            val label = dao.getLabel(id) ?: throw AppError.DatabaseError.NotFound()
            if (label.builtinKey != null) throw invalid(InputProblem.LABEL_BUILTIN)
            dao.deleteLabel(id)
        }
    }

    private suspend fun requireNameFree(name: String, exceptId: Long?) {
        val taken = dao.labelsNow().any { it.id != exceptId && it.name.trim().equals(name, ignoreCase = true) }
        if (taken) throw invalid(InputProblem.LABEL_TAKEN)
    }

    /** Replaces the person's labels with exactly [labelIds]. */
    suspend fun setPersonLabels(personId: Long, labelIds: Set<Long>): DataResult<Unit> = dataCall {
        db.writeTransaction {
            if (dao.personExists(personId) == 0) throw AppError.DatabaseError.NotFound()
            if (labelIds.isNotEmpty() && dao.countLabels(labelIds) != labelIds.size) throw AppError.DatabaseError.NotFound()
            dao.clearPersonLabels(personId)
            dao.insertPersonLabels(labelIds.map { PersonLabelEntity(personId, it) })
        }
    }

    // --- Links ---

    /**
     * Links two people. [otherIs] is what [otherId] is to [personId]; [personIsToOther] is the
     * reverse. Rejects a self-link and a pair already linked in either order.
     */
    suspend fun link(personId: Long, otherId: Long, otherIs: String, personIsToOther: String): DataResult<Long> = dataCall {
        if (personId == otherId) throw invalid(InputProblem.LINK_TO_SELF)
        val toOther = required(otherIs, InputProblem.CONNECTION_BLANK)
        val toPerson = required(personIsToOther, InputProblem.CONNECTION_BLANK)
        db.writeTransaction {
            if (dao.personExists(personId) == 0 || dao.personExists(otherId) == 0) throw AppError.DatabaseError.NotFound()
            val a = minOf(personId, otherId)
            val b = maxOf(personId, otherId)
            if (dao.findLink(a, b) != null) throw invalid(InputProblem.ALREADY_LINKED)
            // label_a_to_b is what b is to a.
            val (aToB, bToA) = if (personId == a) toOther to toPerson else toPerson to toOther
            dao.insertLink(PersonLinkEntity(personA = a, personB = b, labelAToB = aToB, labelBToA = bToA))
        }
    }

    /** [otherIs] is what the other person is to [viewerId]; [viewerIsToOther] is the reverse. */
    suspend fun editLink(linkId: Long, viewerId: Long, otherIs: String, viewerIsToOther: String): DataResult<Unit> = dataCall {
        val toOther = required(otherIs, InputProblem.CONNECTION_BLANK)
        val toViewer = required(viewerIsToOther, InputProblem.CONNECTION_BLANK)
        db.writeTransaction {
            val link = dao.getLink(linkId) ?: throw AppError.DatabaseError.NotFound()
            val updated = when (viewerId) {
                link.personA -> link.copy(labelAToB = toOther, labelBToA = toViewer)
                link.personB -> link.copy(labelAToB = toViewer, labelBToA = toOther)
                else -> throw invalid(InputProblem.NOT_IN_LINK)
            }
            dao.updateLink(updated)
        }
    }

    suspend fun unlink(linkId: Long): DataResult<Unit> = dataCall {
        db.writeTransaction { dao.deleteLink(linkId) }
    }

    private fun invalid(problem: InputProblem) = AppError.ValidationError.Refused(problem)

    private fun required(value: String, problem: InputProblem): String =
        value.trim().ifEmpty { throw invalid(problem) }

    private fun RelationshipLabelEntity.toModel() = RelationshipLabel(id, name, builtinKey, sortOrder)
}
