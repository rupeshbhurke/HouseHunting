package com.rupeshbhurke.househunter.core.data.model

import com.rupeshbhurke.househunter.core.data.db.EntryEntity
import com.rupeshbhurke.househunter.core.data.db.FieldValueEntity
import com.rupeshbhurke.househunter.core.data.repo.EntrySummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryFiltererTest {
    private fun row(
        id: Long,
        title: String = "Flat $id",
        status: EntryStatus = EntryStatus.NEW,
        rating: Int? = null,
        price: Double? = null,
        bhk: String? = null,
        extra: Map<String, FieldValueEntity> = emptyMap(),
        search: String = title.lowercase(),
    ): EntrySummary {
        val values = buildMap {
            price?.let { put("price", FieldValueEntity(id, "price", numValue = it)) }
            bhk?.let { put("bhk", FieldValueEntity(id, "bhk", textValue = it)) }
            putAll(extra)
        }
        return EntrySummary(
            entry = EntryEntity(id = id, collectionId = 1, title = title, status = status, rating = rating, createdAt = 0, updatedAt = 0),
            price = price,
            bhk = bhk,
            values = values,
            searchText = search,
        )
    }

    private val rows = listOf(
        row(1, status = EntryStatus.SHORTLISTED, rating = 4, price = 30_000.0, bhk = "2 BHK", search = "flat 1\nsociety: sunrise apts\nsharma 98765"),
        row(2, status = EntryStatus.REJECTED, rating = 2, price = 45_000.0, bhk = "3 BHK", search = "flat 2\nnote: water pressure is low"),
        row(3, status = EntryStatus.SHORTLISTED, price = 25_000.0, bhk = "2 BHK", search = "flat 3 covered parking"),
        row(4),
    )

    private fun ids(filter: EntryFilter) = EntryFilterer.apply(rows, filter).map { it.entry.id }

    @Test
    fun noFilter_keepsEveryFlatInOrder() {
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(EntryFilter()))
        assertFalse(EntryFilter().isActive)
    }

    @Test
    fun text_mustMatchEveryWordAnywhereInTheFlat() {
        assertEquals(listOf(1L), ids(EntryFilter(text = "sunrise sharma")))
        assertEquals(listOf(2L), ids(EntryFilter(text = "WATER")))
        assertEquals(emptyList<Long>(), ids(EntryFilter(text = "sunrise parking")))
    }

    @Test
    fun statusAndRating_combine() {
        assertEquals(listOf(1L, 3L), ids(EntryFilter(statuses = setOf(EntryStatus.SHORTLISTED))))
        assertEquals(listOf(1L), ids(EntryFilter(statuses = setOf(EntryStatus.SHORTLISTED), minRating = 3)))
    }

    @Test
    fun rangeFilter_usesNumbersAndSkipsFlatsWithoutAValue() {
        val under35k = EntryFilter().withField("price", FieldFilter.Range(null, 35_000.0))
        assertEquals(listOf(1L, 3L), ids(under35k))
        val between = EntryFilter().withField("price", FieldFilter.Range(28_000.0, 50_000.0))
        assertEquals(listOf(1L, 2L), ids(between))
    }

    @Test
    fun choiceFilter_matchesAnyOfTheChoices() {
        assertEquals(listOf(1L, 3L), ids(EntryFilter().withField("bhk", FieldFilter.Choice(setOf("2 BHK")))))
        assertEquals(listOf(1L, 2L, 3L), ids(EntryFilter().withField("bhk", FieldFilter.Choice(setOf("2 BHK", "3 BHK")))))
    }

    @Test
    fun customFieldFilters_workLikeBuiltInOnes() {
        val parking = mapOf("custom_parking" to FieldValueEntity(3, "custom_parking", textValue = "Covered, 2 slots"))
        val withParking = rows.map { if (it.entry.id == 3L) it.copy(values = it.values + parking) else it }

        val result = EntryFilterer.apply(withParking, EntryFilter().withField("custom_parking", FieldFilter.Contains("covered")))
        assertEquals(listOf(3L), result.map { it.entry.id })

        val stars = mapOf("custom_view" to FieldValueEntity(1, "custom_view", numValue = 5.0))
        val rated = rows.map { if (it.entry.id == 1L) it.copy(values = it.values + stars) else it }
        assertEquals(
            listOf(1L),
            EntryFilterer.apply(rated, EntryFilter().withField("custom_view", FieldFilter.MinRating(4))).map { it.entry.id },
        )
    }

    @Test
    fun withField_dropsBlankFiltersAndCountsActiveOnes() {
        val f = EntryFilter(text = "x", minRating = 2)
            .withField("price", FieldFilter.Range(null, 1.0))
            .withField("bhk", FieldFilter.Choice(emptySet()))
            .withField("floor", FieldFilter.Contains("  "))
        assertEquals(setOf("price"), f.fields.keys)
        assertEquals(3, f.activeCount)
        assertTrue(f.withField("price", null).fields.isEmpty())
    }

    private fun located(id: Long, lat: Double?, lng: Double?, base: EntrySummary = rows.first { it.entry.id == id }) =
        base.copy(entry = base.entry.copy(lat = lat, lng = lng))

    // Office at the origin; flats 1, 2, 3 sit roughly 1.1 km, 11 km and 111 km north of it; flat 4 has no position.
    private val near = listOf(
        located(1, 0.01, 0.0),
        located(2, 0.10, 0.0),
        located(3, 1.00, 0.0),
        rows.first { it.entry.id == 4L },
    )
    private fun nearIds(f: EntryFilter) = EntryFilterer.apply(near, f).map { it.entry.id }

    @Test
    fun near_withARadiusKeepsOnlyFlatsInsideItAndDropsThoseWithoutAPosition() {
        val office = NearFilter(0.0, 0.0, radiusKm = 20.0, label = "Office")
        assertEquals(listOf(1L, 2L), nearIds(EntryFilter(near = office)))
        assertEquals(listOf(1L), nearIds(EntryFilter(near = office.copy(radiusKm = 5.0))))
    }

    @Test
    fun near_withoutARadiusKeepsEveryFlatAndCanSortNearestFirst() {
        val office = NearFilter(0.0, 0.0, radiusKm = null, label = "Office")
        assertEquals(listOf(1L, 2L, 3L, 4L), nearIds(EntryFilter(near = office, sort = SortOption.DISTANCE)))
        val reversed = near.reversed()
        assertEquals(
            listOf(1L, 2L, 3L, 4L),
            EntryFilterer.apply(reversed, EntryFilter(near = office, sort = SortOption.DISTANCE)).map { it.entry.id },
        )
    }

    @Test
    fun near_countsAsAFilterAndCombinesWithOthers() {
        val office = NearFilter(0.0, 0.0, radiusKm = 200.0, label = "Office")
        val f = EntryFilter(near = office, statuses = setOf(EntryStatus.SHORTLISTED))
        assertEquals(2, f.activeCount)
        assertEquals(listOf(1L, 3L), nearIds(f))
    }

    @Test
    fun cleared_dropsNearAndFallsBackFromDistanceSort() {
        val f = EntryFilter(near = NearFilter(0.0, 0.0, 5.0, "x"), sort = SortOption.DISTANCE).cleared()
        assertFalse(f.isActive)
        assertEquals(SortOption.RECENT, f.sort)
    }

    @Test
    fun cleared_keepsTheSortOrder() {
        val f = EntryFilter(text = "x", sort = SortOption.RATING).cleared()
        assertFalse(f.isActive)
        assertEquals(SortOption.RATING, f.sort)
    }

    @Test
    fun sorting_putsFlatsWithoutAValueLast() {
        assertEquals(listOf(3L, 1L, 2L, 4L), ids(EntryFilter(sort = SortOption.PRICE_LOW)))
        assertEquals(listOf(2L, 1L, 3L, 4L), ids(EntryFilter(sort = SortOption.PRICE_HIGH)))
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(EntryFilter(sort = SortOption.RATING)))
    }

    private fun planned(id: Long, date: Double?, minutes: Double? = null, locality: String? = null) = row(
        id,
        extra = buildMap {
            date?.let { put(HouseHuntTemplate.Keys.VISIT_DATE, FieldValueEntity(id, HouseHuntTemplate.Keys.VISIT_DATE, numValue = it)) }
            minutes?.let { put(HouseHuntTemplate.Keys.VISIT_TIME, FieldValueEntity(id, HouseHuntTemplate.Keys.VISIT_TIME, numValue = it)) }
            locality?.let { put(HouseHuntTemplate.Keys.LOCALITY, FieldValueEntity(id, HouseHuntTemplate.Keys.LOCALITY, textValue = it)) }
        },
    )

    @Test
    fun visitSort_ordersByDateThenTimeWithUnplannedLast() {
        val day = 86_400_000.0
        val rows = listOf(
            planned(1, date = 2 * day, minutes = 600.0),
            planned(2, date = null),
            planned(3, date = day, minutes = 900.0),
            planned(4, date = day, minutes = 540.0),
            planned(5, date = day),
        )
        val ids = EntryFilterer.apply(rows, EntryFilter(sort = SortOption.VISIT)).map { it.entry.id }
        assertEquals(listOf(5L, 4L, 3L, 1L, 2L), ids)
    }

    @Test
    fun groupByLocality_mergesSpellingsSortsAToZAndPutsUnknownLast() {
        val rows = listOf(
            planned(1, null, locality = "Thane West"),
            planned(2, null),
            planned(3, null, locality = "andheri  east"),
            planned(4, null, locality = "thane west "),
            planned(5, null, locality = "Andheri East"),
        )
        val groups = EntryFilterer.groupByLocality(rows).map { (name, list) -> name to list.map { it.entry.id } }
        assertEquals(
            listOf("andheri east" to listOf(3L, 5L), "Thane West" to listOf(1L, 4L), null to listOf(2L)),
            groups,
        )
    }

    @Test
    fun planVisits_showsFlatsStillToSeeAndIsNotCountedAsGrouping() {
        val plan = EntryFilter.PLAN_VISITS
        assertEquals(setOf(EntryStatus.TO_VISIT, EntryStatus.VISIT_AGAIN), plan.statuses)
        assertEquals(1, plan.activeCount)
        val cleared = plan.cleared()
        assertTrue(cleared.groupByLocality)
        assertEquals(SortOption.VISIT, cleared.sort)
        assertFalse(cleared.isActive)
    }
}
