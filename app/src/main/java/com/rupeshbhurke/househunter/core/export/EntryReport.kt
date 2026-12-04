package com.rupeshbhurke.househunter.core.export

import com.rupeshbhurke.househunter.core.data.db.ReferencePointEntity
import com.rupeshbhurke.househunter.core.data.model.ContactRole
import com.rupeshbhurke.househunter.core.data.model.FieldResolver
import com.rupeshbhurke.househunter.core.data.model.NoteKind
import com.rupeshbhurke.househunter.core.data.repo.EntryDetail
import com.rupeshbhurke.househunter.core.data.repo.NoteItem
import com.rupeshbhurke.househunter.core.data.repo.ReferencePointRepository
import com.rupeshbhurke.househunter.core.util.Coordinates
import com.rupeshbhurke.househunter.core.util.FieldFormat
import com.rupeshbhurke.househunter.core.util.Geo
import java.util.Locale

/** Words the report needs from string resources, passed in so the report itself stays plain Kotlin. */
data class ReportLabels(
    val status: String,
    val rating: String,
    val location: String,
    val contacts: String,
    val notes: String,
    val audioNote: String,
    val videoNote: String,
    val photos: String,
    val distanceTo: (km: String, place: String) -> String,
    val role: (ContactRole) -> String,
)

/** One heading with "label: value" rows under it. */
data class ReportSection(val title: String, val rows: List<Pair<String, String>>)

/**
 * The text of a flat's export: everything filled in, nothing blank, in the same groups as the
 * detail screen. Kept apart from the PDF drawing so it can be tested on the JVM.
 */
data class EntryReport(
    val title: String,
    val sections: List<ReportSection>,
    /** A Google Maps link, or null when the flat has no position. */
    val mapLink: String?,
    /** Heading above the photo thumbnails. */
    val photosTitle: String,
) {
    companion object {
        fun build(
            detail: EntryDetail,
            notes: List<NoteItem>,
            points: List<ReferencePointEntity>,
            statusLabel: String,
            labels: ReportLabels,
        ): EntryReport {
            val entry = detail.entry
            val sections = mutableListOf<ReportSection>()

            val summary = buildList {
                add(labels.status to statusLabel)
                entry.rating?.let { add(labels.rating to "★ $it/5") }
            }
            sections += ReportSection(entry.title, summary)

            val lat = entry.lat
            val lng = entry.lng
            if (lat != null && lng != null) {
                val rows = buildList {
                    add(labels.location to Coordinates.format(lat, lng))
                    ReferencePointRepository.distances(entry, points).forEach { (point, km) ->
                        add("" to labels.distanceTo(Geo.format(km), point.name))
                    }
                }
                sections += ReportSection(labels.location, rows)
            }

            val filled = detail.fields.filterNot { it.isBlank }
            FieldResolver.groupInOrder(filled) { it.def.group }.forEach { (group, fields) ->
                val rows = fields.mapNotNull { field ->
                    FieldFormat.display(field.def.type, field.text, field.number)?.let { field.def.label to it }
                }
                if (rows.isNotEmpty()) sections += ReportSection(group, rows)
            }

            if (detail.contacts.isNotEmpty()) {
                sections += ReportSection(labels.contacts, detail.contacts.map { "${it.name} (${labels.role(it.role)})" to it.phone })
            }

            val noteRows = notes.mapNotNull { item ->
                val text = when (item.note.kind) {
                    NoteKind.TEXT -> item.note.text?.takeIf { it.isNotBlank() }
                    NoteKind.AUDIO -> labels.audioNote
                    NoteKind.VIDEO -> labels.videoNote
                } ?: return@mapNotNull null
                FieldFormat.dateTime(item.note.createdAt) to text
            }
            if (noteRows.isNotEmpty()) sections += ReportSection(labels.notes, noteRows)

            return EntryReport(
                title = entry.title,
                sections = sections,
                mapLink = if (lat != null && lng != null) mapLink(lat, lng) else null,
                photosTitle = labels.photos,
            )
        }

        fun mapLink(lat: Double, lng: Double): String =
            "https://www.google.com/maps/search/?api=1&query=" + String.format(Locale.US, "%.6f,%.6f", lat, lng)

        /** A file name made from the title: letters, digits and dashes only, never empty. */
        fun fileName(title: String): String =
            title.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').take(60).ifEmpty { "flat" }
    }
}
