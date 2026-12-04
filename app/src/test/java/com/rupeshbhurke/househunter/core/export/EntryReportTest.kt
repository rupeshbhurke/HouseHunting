package com.rupeshbhurke.househunter.core.export

import com.rupeshbhurke.househunter.core.data.db.ContactEntity
import com.rupeshbhurke.househunter.core.data.db.EntryEntity
import com.rupeshbhurke.househunter.core.data.db.NoteEntity
import com.rupeshbhurke.househunter.core.data.db.ReferencePointEntity
import com.rupeshbhurke.househunter.core.data.model.ContactRole
import com.rupeshbhurke.househunter.core.data.model.EntryStatus
import com.rupeshbhurke.househunter.core.data.model.FieldScope
import com.rupeshbhurke.househunter.core.data.model.HouseHuntTemplate
import com.rupeshbhurke.househunter.core.data.model.HouseHuntTemplate.Keys
import com.rupeshbhurke.househunter.core.data.model.NoteKind
import com.rupeshbhurke.househunter.core.data.model.ScopedField
import com.rupeshbhurke.househunter.core.data.repo.EntryDetail
import com.rupeshbhurke.househunter.core.data.repo.FieldEntry
import com.rupeshbhurke.househunter.core.data.repo.NoteItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryReportTest {
    private val labels = ReportLabels(
        status = "Status", rating = "Rating", location = "Location", contacts = "Contacts",
        notes = "Notes", audioNote = "Audio note", videoNote = "Video note", photos = "Photos",
        distanceTo = { km, place -> "$km from $place" },
        role = { it.name.lowercase() },
    )

    private fun field(key: String, text: String? = null, number: Double? = null) =
        FieldEntry(ScopedField(HouseHuntTemplate.fields.first { it.key == key }, FieldScope.TEMPLATE), text, number)

    private val entry = EntryEntity(
        id = 1, collectionId = 1, title = "Sunrise 402", status = EntryStatus.SHORTLISTED, rating = 4,
        lat = 19.0, lng = 72.8, createdAt = 0, updatedAt = 0,
    )

    @Test
    fun build_listsOnlyFilledFieldsInGroupOrderWithContactsNotesAndMapLink() {
        val detail = EntryDetail(
            entry = entry,
            fields = listOf(
                field(Keys.PRICE, number = 9_500_000.0),
                field(Keys.DEPOSIT),
                field(Keys.LOCALITY, text = "Andheri East"),
                field(Keys.FLAT_TYPE, text = "Free sale"),
            ),
            contacts = listOf(ContactEntity(entryId = 1, role = ContactRole.AGENT, name = "Sharma", phone = "98765")),
        )
        val notes = listOf(
            NoteItem(NoteEntity(entryId = 1, kind = NoteKind.TEXT, text = "Low water pressure", createdAt = 0), null),
            NoteItem(NoteEntity(entryId = 1, kind = NoteKind.TEXT, text = "  ", createdAt = 0), null),
            NoteItem(NoteEntity(entryId = 1, kind = NoteKind.AUDIO, createdAt = 0), null),
        )
        val office = ReferencePointEntity(name = "Office", lat = 19.0, lng = 72.9)

        val report = EntryReport.build(detail, notes, listOf(office), "Shortlisted", labels)

        assertEquals(
            listOf("Sunrise 402", "Location", "Locality", "Building", "Money", "Contacts", "Notes"),
            report.sections.map { it.title },
        )
        assertEquals(listOf("Status" to "Shortlisted", "Rating" to "★ 4/5"), report.sections[0].rows)
        assertEquals("10.5 km from Office", report.sections[1].rows[1].second)
        assertEquals(listOf("Rent / price" to "₹ 95,00,000"), report.sections.first { it.title == "Money" }.rows)
        assertEquals(listOf("Sharma (agent)" to "98765"), report.sections.first { it.title == "Contacts" }.rows)
        assertEquals(listOf("Low water pressure", "Audio note"), report.sections.last().rows.map { it.second })
        assertEquals("https://www.google.com/maps/search/?api=1&query=19.000000,72.800000", report.mapLink)
    }

    @Test
    fun build_withoutPositionHasNoLocationOrMapLink() {
        val report = EntryReport.build(
            EntryDetail(entry.copy(lat = null, lng = null, rating = null), emptyList(), emptyList()),
            emptyList(), emptyList(), "New", labels,
        )
        assertEquals(listOf("Sunrise 402"), report.sections.map { it.title })
        assertEquals(listOf("Status" to "New"), report.sections[0].rows)
        assertNull(report.mapLink)
    }

    @Test
    fun fileName_keepsOnlySafeCharacters() {
        assertEquals("Flat-1-4-Dec-copy", EntryReport.fileName("Flat 1 – 4 Dec (copy)"))
        assertEquals("flat", EntryReport.fileName("—"))
    }
}
